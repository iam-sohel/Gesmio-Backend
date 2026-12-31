package com.gesmio.platform.tasks.service;

import com.gesmio.platform.audit.service.AuditService;
import com.gesmio.platform.common.dto.PageResponse;
import com.gesmio.platform.common.exception.BadRequestException;
import com.gesmio.platform.common.exception.ConflictException;
import com.gesmio.platform.common.exception.ResourceNotFoundException;
import com.gesmio.platform.common.security.QueryRequestGuard;
import com.gesmio.platform.common.security.SecurityUtils;
import com.gesmio.platform.common.security.ScopedAuthorizationService;
import com.gesmio.platform.projects.entity.Milestone;
import com.gesmio.platform.projects.repository.MilestoneRepository;
import com.gesmio.platform.projects.repository.ProjectMemberRepository;
import com.gesmio.platform.projects.repository.ProjectRepository;
import com.gesmio.platform.employees.repository.EmployeeRepository;
import com.gesmio.platform.employees.entity.Employee;
import com.gesmio.platform.tasks.entity.Task;
import com.gesmio.platform.tasks.repository.TaskAssignmentRepository;
import com.gesmio.platform.tasks.repository.TaskRepository;
import jakarta.persistence.criteria.Predicate;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional
public class TaskService {

    private static final Set<String> RESERVED_PARAMS = Set.of("page", "size", "sort");
    private static final Set<String> ALLOWED_FILTERS = Set.of(
            "id", "projectId", "milestoneId", "title", "status",
            "priority", "startDate", "dueDate", "createdBy"
    );
    private static final Set<String> VALID_STATUSES =
            Set.of("TODO", "IN_PROGRESS", "BLOCKED", "IN_REVIEW", "DONE");
    private static final Set<String> VALID_PRIORITIES =
            Set.of("LOW", "MEDIUM", "HIGH", "URGENT");

    private final TaskRepository repository;
    private final TaskAssignmentRepository assignments;
    private final ProjectRepository projects;
    private final MilestoneRepository milestones;
    private final ProjectMemberRepository projectMembers;
    private final AuditService auditService;
    private final EmployeeRepository employees;
    private final ScopedAuthorizationService scopedAuthorization;

    public TaskService(
            TaskRepository repository,
            TaskAssignmentRepository assignments,
            ProjectRepository projects,
            MilestoneRepository milestones,
            ProjectMemberRepository projectMembers,
            AuditService auditService, EmployeeRepository employees, ScopedAuthorizationService scopedAuthorization) {
        this.repository = repository;
        this.assignments = assignments;
        this.projects = projects;
        this.milestones = milestones;
        this.projectMembers = projectMembers;
        this.auditService = auditService;
        this.employees = employees;
        this.scopedAuthorization = scopedAuthorization;
    }

    private UUID currentEmployeeId() {
        return employees.findByUserId(SecurityUtils.currentUserId()).map(Employee::getId).orElse(null);
    }

    private void requireProjectRead(UUID projectId) {
        if (SecurityUtils.isPrivileged() || SecurityUtils.hasAuthority("PERM_PROJECT_READ") || SecurityUtils.hasAuthority("PERM_PROJECT_WRITE") || SecurityUtils.hasAuthority("PERM_TASK_READ") || SecurityUtils.hasAuthority("PERM_TASK_WRITE")) return;
        UUID employeeId = currentEmployeeId();
        boolean owner = employeeId != null && projects.findById(projectId).map(p -> employeeId.equals(p.getOwnerEmployeeId())).orElse(false);
        boolean member = employeeId != null && projectMembers.existsByProjectIdAndEmployeeIdAndLeftAtIsNull(projectId, employeeId);
        boolean scoped = scopedAuthorization.hasPermission("PROJECT", projectId, "PROJECT_READ")
                || scopedAuthorization.hasPermission("PROJECT", projectId, "PROJECT_WRITE");
        if (!owner && !member && !scoped) throw new org.springframework.security.access.AccessDeniedException("You are not a member of this project");
    }

    public void assertTaskWriteAccess(UUID taskId) {
        Task task = repository.findById(taskId).orElseThrow(() -> new ResourceNotFoundException("Task not found: " + taskId));
        requireProjectWrite(task.getProjectId());
    }

    private void requireProjectWrite(UUID projectId) {
        if (SecurityUtils.isPrivileged() || SecurityUtils.hasAuthority("PERM_PROJECT_WRITE") || SecurityUtils.hasAuthority("PERM_TASK_WRITE")) return;
        UUID employeeId = currentEmployeeId();
        boolean owner = employeeId != null && projects.findById(projectId).map(p -> employeeId.equals(p.getOwnerEmployeeId())).orElse(false);
        if (!owner && !scopedAuthorization.hasPermission("PROJECT", projectId, "PROJECT_WRITE"))
            throw new org.springframework.security.access.AccessDeniedException("Project write permission is required");
    }

    @Transactional(readOnly = true)
    public PageResponse<Task> list(Map<String, String> filters, Pageable pageable) {
        if (filters == null || pageable == null) {
            throw new BadRequestException("Filters and pagination are required");
        }
        QueryRequestGuard.validate(Task.class, filters, pageable);

        Specification<Task> spec = (root, query, cb) -> {
            var predicates = new ArrayList<Predicate>();
            for (Map.Entry<String, String> entry : filters.entrySet()) {
                String field = entry.getKey();
                if (RESERVED_PARAMS.contains(field)) {
                    continue;
                }
                if (!ALLOWED_FILTERS.contains(field)) {
                    throw new BadRequestException("Filtering by '" + field + "' is not allowed");
                }
                String raw = entry.getValue();
                if (raw == null || raw.isBlank()) {
                    throw new BadRequestException("Filter value cannot be empty: " + field);
                }
                Object value = convertFilter(field, raw);
                predicates.add(cb.equal(root.get(field), value));
            }
            return cb.and(predicates.toArray(new Predicate[0]));
        };

        if (!SecurityUtils.isPrivileged() && !SecurityUtils.hasAuthority("PERM_TASK_READ") && !SecurityUtils.hasAuthority("PERM_TASK_WRITE") && !SecurityUtils.hasAuthority("PERM_PROJECT_READ") && !SecurityUtils.hasAuthority("PERM_PROJECT_WRITE")) {
            UUID employeeId = currentEmployeeId();
            if (employeeId == null) spec = spec.and((root, query, cb) -> cb.disjunction());
            else {
                Specification<Task> scope = (root, query, cb) -> {
                    var memberSub = query.subquery(Long.class);
                    var member = memberSub.from(com.gesmio.platform.projects.entity.ProjectMember.class);
                    memberSub.select(cb.literal(1L)).where(cb.equal(member.get("projectId"), root.get("projectId")),
                            cb.equal(member.get("employeeId"), employeeId), cb.isNull(member.get("leftAt")));
                    var ownerSub = query.subquery(Long.class);
                    var project = ownerSub.from(com.gesmio.platform.projects.entity.Project.class);
                    ownerSub.select(cb.literal(1L)).where(cb.equal(project.get("id"), root.get("projectId")), cb.equal(project.get("ownerEmployeeId"), employeeId));
                    var visible = new ArrayList<Predicate>();
                    visible.add(cb.exists(memberSub));
                    visible.add(cb.exists(ownerSub));
                    var scopedIds = scopedAuthorization.allowedScopeIds("PROJECT", "PROJECT_READ");
                    scopedIds.addAll(scopedAuthorization.allowedScopeIds("PROJECT", "PROJECT_WRITE"));
                    if (!scopedIds.isEmpty()) visible.add(root.get("projectId").in(scopedIds));
                    return cb.or(visible.toArray(new Predicate[0]));
                };
                spec = spec.and(scope);
            }
        }
        Page<Task> page = repository.findAll(spec, pageable);
        return PageResponse.of(page);
    }

    @Transactional(readOnly = true)
    public Task get(UUID id) {
        if (id == null) {
            throw new BadRequestException("Task ID is required");
        }
        Task task = repository.findById(id).orElseThrow(() -> new ResourceNotFoundException("Task not found: " + id));
        requireProjectRead(task.getProjectId());
        return task;
    }

    public Task create(Task request) {
        if (request == null) {
            throw new BadRequestException("Task request body is required");
        }
        normalizeAndValidate(request);
        validateProjectAndMilestone(request.getProjectId(), request.getMilestoneId());
        requireProjectWrite(request.getProjectId());

        Task entity = new Task();
        entity.setProjectId(request.getProjectId());
        entity.setMilestoneId(request.getMilestoneId());
        entity.setTitle(request.getTitle());
        entity.setDescription(request.getDescription());
        entity.setStatus(request.getStatus());
        entity.setPriority(request.getPriority());
        entity.setStartDate(request.getStartDate());
        entity.setDueDate(request.getDueDate());
        entity.setCreatedBy(SecurityUtils.currentUserIdOrNull());

        Task saved = repository.saveAndFlush(entity);
        auditService.record("CREATE", "tasks", saved.getId(), "SUCCESS");
        return saved;
    }

    public Task update(UUID id, Task patch) {
        if (id == null) {
            throw new BadRequestException("Task ID is required");
        }
        if (patch == null) {
            throw new BadRequestException("Task request body is required");
        }

        Task existing = get(id);
        requireProjectWrite(existing.getProjectId());
        boolean changed = false;

        UUID projectId = patch.getProjectId() != null ? patch.getProjectId() : existing.getProjectId();
        UUID milestoneId = patch.getMilestoneId() != null ? patch.getMilestoneId() : existing.getMilestoneId();
        validateProjectAndMilestone(projectId, milestoneId);
        if (!projectId.equals(existing.getProjectId())) requireProjectWrite(projectId);

        if (!projectId.equals(existing.getProjectId())
                && assignments.existsByTaskIdAndRevokedAtIsNull(id)) {
            throw new ConflictException(
                    "Cannot move a task to another project while active assignments exist");
        }

        if (patch.getProjectId() != null) {
            existing.setProjectId(patch.getProjectId());
            changed = true;
        }
        if (patch.getMilestoneId() != null) {
            existing.setMilestoneId(patch.getMilestoneId());
            changed = true;
        }
        if (patch.getTitle() != null) {
            existing.setTitle(patch.getTitle());
            changed = true;
        }
        if (patch.getDescription() != null) {
            existing.setDescription(patch.getDescription());
            changed = true;
        }
        if (patch.getStatus() != null) {
            existing.setStatus(patch.getStatus());
            changed = true;
        }
        if (patch.getPriority() != null) {
            existing.setPriority(patch.getPriority());
            changed = true;
        }
        if (patch.getStartDate() != null) {
            existing.setStartDate(patch.getStartDate());
            changed = true;
        }
        if (patch.getDueDate() != null) {
            existing.setDueDate(patch.getDueDate());
            changed = true;
        }

        if (!changed) {
            throw new BadRequestException("At least one task field must be provided");
        }
        normalizeAndValidate(existing);

        Task saved = repository.saveAndFlush(existing);
        auditService.record("UPDATE", "tasks", id, "SUCCESS");
        return saved;
    }

    public Task updateAssignedTaskStatus(UUID taskId, UUID employeeId, String requestedStatus) {
        if (taskId == null || employeeId == null) {
            throw new BadRequestException("Task ID and employee ID are required");
        }
        String next = normalizeStatus(requestedStatus);
        if (!SecurityUtils.isPrivileged()) {
            UUID currentEmployee = currentEmployeeId();
            if (currentEmployee == null || !currentEmployee.equals(employeeId))
                throw new org.springframework.security.access.AccessDeniedException("Cannot update another employee's task status");
        }

        if (!assignments.existsByTaskIdAndEmployeeIdAndRevokedAtIsNull(taskId, employeeId)) {
            throw new ResourceNotFoundException("Task not found or not assigned to you");
        }

        Task task = repository.findForUpdate(taskId)
                .orElseThrow(() -> new ResourceNotFoundException("Task not found"));

        String current = task.getStatus();
        if (!isAllowedTransition(current, next)) {
            throw new ConflictException(
                    "Task status cannot transition from " + current + " to " + next);
        }

        task.setStatus(next);
        auditService.record("TASK_STATUS", "tasks", taskId, "SUCCESS");
        return task;
    }

    public void delete(UUID id) {
        Task existing = get(id);
        requireProjectWrite(existing.getProjectId());
        if (assignments.existsByTaskIdAndRevokedAtIsNull(id)) {
            throw new ConflictException(
                    "Task has active assignments. Revoke assignments before deleting the task");
        }
        try {
            repository.delete(existing);
            repository.flush();
        } catch (DataIntegrityViolationException ex) {
            throw new ConflictException("Task is referenced by other records and cannot be deleted");
        }
        auditService.record("DELETE", "tasks", id, "SUCCESS");
    }

    private void validateProjectAndMilestone(UUID projectId, UUID milestoneId) {
        if (projectId == null) {
            throw new BadRequestException("Project ID is required");
        }
        if (!projects.existsById(projectId)) {
            throw new ResourceNotFoundException("Project not found: " + projectId);
        }
        if (milestoneId != null) {
            Milestone milestone = milestones.findById(milestoneId)
                    .orElseThrow(() -> new ResourceNotFoundException(
                            "Milestone not found: " + milestoneId));
            if (!projectId.equals(milestone.getProjectId())) {
                throw new BadRequestException(
                        "Milestone does not belong to the selected project");
            }
        }
    }

    private void normalizeAndValidate(Task task) {
        if (task.getTitle() == null || task.getTitle().isBlank()) {
            throw new BadRequestException("Task title is required");
        }
        String title = task.getTitle().trim();
        if (title.length() > 255) {
            throw new BadRequestException("Task title must not exceed 255 characters");
        }
        task.setTitle(title);

        if (task.getDescription() != null) {
            String description = task.getDescription().trim();
            if (description.length() > 5000) {
                throw new BadRequestException("Task description must not exceed 5000 characters");
            }
            task.setDescription(description.isEmpty() ? null : description);
        }

        task.setStatus(normalizeStatus(task.getStatus()));
        task.setPriority(normalizePriority(task.getPriority()));

        if (task.getStartDate() != null && task.getDueDate() != null
                && task.getDueDate().isBefore(task.getStartDate())) {
            throw new BadRequestException("Task due date cannot be before start date");
        }
    }

    private static String normalizeStatus(String value) {
        if (value == null || value.isBlank()) {
            throw new BadRequestException("Task status is required");
        }
        String normalized = value.trim().toUpperCase(Locale.ROOT);
        if (!VALID_STATUSES.contains(normalized)) {
            throw new BadRequestException("Invalid task status: " + value);
        }
        return normalized;
    }

    private static String normalizePriority(String value) {
        if (value == null || value.isBlank()) {
            throw new BadRequestException("Task priority is required");
        }
        String normalized = value.trim().toUpperCase(Locale.ROOT);
        if (!VALID_PRIORITIES.contains(normalized)) {
            throw new BadRequestException("Invalid task priority: " + value);
        }
        return normalized;
    }

    private static boolean isAllowedTransition(String currentValue, String next) {
        String current = currentValue == null
                ? "TODO" : currentValue.trim().toUpperCase(Locale.ROOT);
        if (current.equals(next)) {
            return true;
        }
        return switch (current) {
            case "TODO" -> Set.of("IN_PROGRESS", "BLOCKED").contains(next);
            case "IN_PROGRESS" -> Set.of("TODO", "BLOCKED", "IN_REVIEW", "DONE").contains(next);
            case "BLOCKED" -> Set.of("TODO", "IN_PROGRESS").contains(next);
            case "IN_REVIEW" -> Set.of("IN_PROGRESS", "DONE").contains(next);
            case "DONE" -> Set.of("IN_PROGRESS").contains(next);
            default -> false;
        };
    }

    private static Object convertFilter(String field, String raw) {
        try {
            return switch (field) {
                case "id", "projectId", "milestoneId", "createdBy" -> UUID.fromString(raw.trim());
                case "startDate", "dueDate" -> LocalDate.parse(raw.trim());
                case "title", "status", "priority" -> raw.trim();
                default -> throw new IllegalArgumentException("Unsupported filter");
            };
        } catch (RuntimeException ex) {
            throw new BadRequestException("Invalid value for filter '" + field + "': " + raw);
        }
    }
}
