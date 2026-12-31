package com.gesmio.platform.tasks.service;

import com.gesmio.platform.audit.service.AuditService;
import com.gesmio.platform.common.dto.PageResponse;
import com.gesmio.platform.common.exception.BadRequestException;
import com.gesmio.platform.common.exception.ConflictException;
import com.gesmio.platform.common.exception.ResourceNotFoundException;
import com.gesmio.platform.common.security.QueryRequestGuard;
import com.gesmio.platform.common.security.SecurityUtils;
import com.gesmio.platform.employees.repository.EmployeeRepository;
import com.gesmio.platform.projects.repository.ProjectMemberRepository;
import com.gesmio.platform.tasks.entity.Task;
import com.gesmio.platform.tasks.entity.TaskAssignment;
import com.gesmio.platform.tasks.repository.TaskAssignmentRepository;
import com.gesmio.platform.tasks.repository.TaskRepository;
import jakarta.persistence.criteria.Predicate;
import java.util.ArrayList;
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
public class TaskAssignmentService {

    private static final Set<String> RESERVED_PARAMS = Set.of("page", "size", "sort");
    private static final Set<String> ALLOWED_FILTERS =
            Set.of("id", "taskId", "employeeId", "isPrimary", "assignedBy", "revokedAt");

    private final TaskAssignmentRepository repository;
    private final TaskRepository tasks;
    private final EmployeeRepository employees;
    private final ProjectMemberRepository projectMembers;
    private final AuditService auditService;
    private final TaskService taskService;

    public TaskAssignmentService(
            TaskAssignmentRepository repository,
            TaskRepository tasks,
            EmployeeRepository employees,
            ProjectMemberRepository projectMembers,
            AuditService auditService, TaskService taskService) {
        this.repository = repository;
        this.tasks = tasks;
        this.employees = employees;
        this.projectMembers = projectMembers;
        this.auditService = auditService;
        this.taskService = taskService;
    }

    @Transactional(readOnly = true)
    public PageResponse<TaskAssignment> list(Map<String, String> filters, Pageable pageable) {
        if (filters == null || pageable == null) {
            throw new BadRequestException("Filters and pagination are required");
        }
        QueryRequestGuard.validate(TaskAssignment.class, filters, pageable);

        Specification<TaskAssignment> spec = (root, query, cb) -> {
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
                Object value = switch (field) {
                    case "id", "taskId", "employeeId", "assignedBy" -> parseUuid(field, raw);
                    case "isPrimary" -> parseBoolean(field, raw);
                    case "revokedAt" -> parseInstant(field, raw);
                    default -> throw new BadRequestException("Unsupported filter: " + field);
                };
                predicates.add(cb.equal(root.get(field), value));
            }
            return cb.and(predicates.toArray(new Predicate[0]));
        };

        String taskFilter = filters.get("taskId");
        if (!SecurityUtils.isPrivileged() && !SecurityUtils.hasAuthority("PERM_TASK_READ")
                && (taskFilter == null || taskFilter.isBlank()))
            throw new org.springframework.security.access.AccessDeniedException("A taskId filter is required for scoped assignment queries");
        if (taskFilter != null && !taskFilter.isBlank()) taskService.get(parseUuid("taskId", taskFilter));
        Page<TaskAssignment> page = repository.findAll(spec, pageable);
        return PageResponse.of(page);
    }

    @Transactional(readOnly = true)
    public TaskAssignment get(UUID id) {
        if (id == null) {
            throw new BadRequestException("Task assignment ID is required");
        }
        TaskAssignment assignment = repository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Task assignment not found: " + id));
        taskService.get(assignment.getTaskId());
        return assignment;
    }

    public TaskAssignment create(TaskAssignment request) {
        validateRequiredFields(request);
        taskService.assertTaskWriteAccess(request.getTaskId());
        Task task = tasks.findById(request.getTaskId())
                .orElseThrow(() -> new ResourceNotFoundException("Task not found"));
        if (!employees.existsById(request.getEmployeeId())) {
            throw new ResourceNotFoundException("Employee not found");
        }
        if (!projectMembers.existsByProjectIdAndEmployeeIdAndLeftAtIsNull(
                task.getProjectId(), request.getEmployeeId())) {
            throw new BadRequestException(
                    "Employee must be an active member of the task's project");
        }
        if (repository.existsByTaskIdAndEmployeeIdAndRevokedAtIsNull(
                request.getTaskId(), request.getEmployeeId())) {
            throw new ConflictException("Employee is already assigned to this task");
        }

        boolean primary = Boolean.TRUE.equals(request.getIsPrimary());
        if (primary && repository.existsByTaskIdAndIsPrimaryTrueAndRevokedAtIsNull(
                request.getTaskId())) {
            throw new ConflictException("Task already has an active primary assignee");
        }

        TaskAssignment entity = new TaskAssignment();
        entity.setTaskId(request.getTaskId());
        entity.setEmployeeId(request.getEmployeeId());
        entity.setIsPrimary(primary);
        entity.setAssignedBy(SecurityUtils.currentUserIdOrNull());
        entity.setRevokedAt(null);

        try {
            TaskAssignment saved = repository.saveAndFlush(entity);
            auditService.record("CREATE", "task_assignments", saved.getId(), "SUCCESS");
            return saved;
        } catch (DataIntegrityViolationException ex) {
            throw new ConflictException("Task assignment conflicts with existing data");
        }
    }

    public TaskAssignment update(UUID id, TaskAssignment patch) {
        if (id == null) {
            throw new BadRequestException("Task assignment ID is required");
        }
        if (patch == null) {
            throw new BadRequestException("Task assignment request body is required");
        }
        TaskAssignment existing = get(id);
        taskService.assertTaskWriteAccess(existing.getTaskId());
        if (existing.getRevokedAt() != null) {
            throw new ConflictException("Revoked task assignment cannot be updated");
        }

        // Assignment identity is immutable. Create a new assignment after revocation.
        if (patch.getTaskId() != null && !patch.getTaskId().equals(existing.getTaskId())) {
            throw new BadRequestException("Task ID cannot be changed on an existing assignment");
        }
        if (patch.getEmployeeId() != null && !patch.getEmployeeId().equals(existing.getEmployeeId())) {
            throw new BadRequestException("Employee ID cannot be changed on an existing assignment");
        }
        if (patch.getIsPrimary() == null) {
            throw new BadRequestException("Primary assignment flag is required");
        }

        boolean primary = patch.getIsPrimary();
        if (primary && !Boolean.TRUE.equals(existing.getIsPrimary())
                && repository.existsByTaskIdAndIsPrimaryTrueAndRevokedAtIsNullAndIdNot(
                        existing.getTaskId(), id)) {
            throw new ConflictException("Task already has an active primary assignee");
        }

        existing.setIsPrimary(primary);
        TaskAssignment saved = repository.saveAndFlush(existing);
        auditService.record("UPDATE", "task_assignments", id, "SUCCESS");
        return saved;
    }

    /**
     * DELETE endpoint is retained for API compatibility, but revokes the assignment
     * instead of deleting its history.
     */
    public void delete(UUID id) {
        TaskAssignment existing = get(id);
        taskService.assertTaskWriteAccess(existing.getTaskId());
        if (existing.getRevokedAt() != null) {
            throw new ConflictException("Task assignment is already revoked");
        }
        existing.setRevokedAt(java.time.Instant.now());
        repository.saveAndFlush(existing);
        auditService.record("REVOKE", "task_assignments", id, "SUCCESS");
    }

    private static void validateRequiredFields(TaskAssignment request) {
        if (request == null) {
            throw new BadRequestException("Task assignment request body is required");
        }
        if (request.getTaskId() == null) {
            throw new BadRequestException("Task ID is required");
        }
        if (request.getEmployeeId() == null) {
            throw new BadRequestException("Employee ID is required");
        }
    }

    private static UUID parseUuid(String field, String value) {
        try {
            return UUID.fromString(value.trim());
        } catch (IllegalArgumentException ex) {
            throw new BadRequestException("Invalid UUID for filter '" + field + "'");
        }
    }

    private static Boolean parseBoolean(String field, String value) {
        if (!"true".equalsIgnoreCase(value) && !"false".equalsIgnoreCase(value)) {
            throw new BadRequestException("Invalid boolean for filter '" + field + "'");
        }
        return Boolean.valueOf(value);
    }

    private static java.time.Instant parseInstant(String field, String value) {
        try {
            return java.time.Instant.parse(value.trim());
        } catch (RuntimeException ex) {
            throw new BadRequestException("Invalid timestamp for filter '" + field + "'");
        }
    }
}
