package com.gesmio.platform.projects.service;

import com.gesmio.platform.audit.service.AuditService;
import com.gesmio.platform.common.dto.PageResponse;
import com.gesmio.platform.common.exception.BadRequestException;
import com.gesmio.platform.common.exception.ResourceNotFoundException;
import com.gesmio.platform.common.security.QueryRequestGuard;
import com.gesmio.platform.common.security.SecurityUtils;
import com.gesmio.platform.common.security.ScopedAuthorizationService;
import com.gesmio.platform.employees.repository.EmployeeRepository;
import com.gesmio.platform.employees.entity.Employee;
import com.gesmio.platform.projects.entity.Project;
import com.gesmio.platform.projects.repository.MilestoneRepository;
import com.gesmio.platform.projects.repository.ProjectMemberRepository;
import com.gesmio.platform.projects.repository.ProjectRepository;
import jakarta.persistence.criteria.Predicate;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional
public class ProjectService {
    private static final Set<String> FILTERS = Set.of("productId", "code", "name", "status", "ownerEmployeeId", "createdBy", "startDate", "endDate");
    private static final Set<String> RESERVED = Set.of("page", "size", "sort");
    private static final Set<String> STATUSES = Set.of("PLANNED", "IN_PROGRESS", "ON_HOLD", "COMPLETED", "CANCELLED");
    private final ProjectRepository repository;
    private final ProjectMemberRepository memberRepository;
    private final MilestoneRepository milestoneRepository;
    private final EmployeeRepository employeeRepository;
    private final AuditService auditService;
    private final ScopedAuthorizationService scopedAuthorization;

    public ProjectService(ProjectRepository repository, ProjectMemberRepository memberRepository, MilestoneRepository milestoneRepository, EmployeeRepository employeeRepository, AuditService auditService, ScopedAuthorizationService scopedAuthorization) {
        this.repository = repository; this.memberRepository = memberRepository; this.milestoneRepository = milestoneRepository;
        this.employeeRepository = employeeRepository; this.auditService = auditService; this.scopedAuthorization = scopedAuthorization;
    }

    private UUID currentEmployeeId() {
        return employeeRepository.findByUserId(SecurityUtils.currentUserId()).map(Employee::getId).orElse(null);
    }

    public void assertReadAccess(UUID projectId) { get(projectId); }

    public void assertWriteAccess(UUID projectId) {
        Project project = repository.findById(projectId).orElseThrow(() -> new ResourceNotFoundException("Project not found: " + projectId));
        UUID employeeId = currentEmployeeId();
        if (!SecurityUtils.isPrivileged() && !SecurityUtils.hasAuthority("PERM_PROJECT_WRITE") && (employeeId == null || (!employeeId.equals(project.getOwnerEmployeeId()) && !scopedAuthorization.hasPermission("PROJECT", projectId, "PROJECT_WRITE"))))
            throw new org.springframework.security.access.AccessDeniedException("Only the project owner or an administrator can modify this project");
    }

    @Transactional(readOnly = true)
    public PageResponse<Project> list(Map<String,String> filters, Pageable pageable) {
        Map<String,String> safe=filters==null?Map.of():filters;
        QueryRequestGuard.validate(Project.class,safe,pageable);
        for(String k:safe.keySet()) if(!RESERVED.contains(k)&&!FILTERS.contains(k)) throw new BadRequestException("Filtering by '"+k+"' is not supported");
        Specification<Project> spec=(root,q,cb)->{
            var ps=new ArrayList<Predicate>();
            safe.forEach((k,v)->{
                if(RESERVED.contains(k)) return;
                if(v==null||v.isBlank()) throw new BadRequestException("Filter '"+k+"' cannot be empty");
                String s=v.trim();
                try {
                    switch(k) {
                        case "productId","ownerEmployeeId","createdBy" -> ps.add(cb.equal(root.get(k),UUID.fromString(s)));
                        case "code" -> ps.add(cb.equal(cb.upper(root.get("code")),s.toUpperCase(Locale.ROOT)));
                        case "name" -> ps.add(cb.like(cb.lower(root.get("name")),"%"+s.toLowerCase(Locale.ROOT)+"%"));
                        case "status" -> ps.add(cb.equal(root.get("status"),normalizeStatus(s)));
                        case "startDate" -> ps.add(cb.equal(root.get("startDate"),LocalDate.parse(s)));
                        case "endDate" -> ps.add(cb.equal(root.get("endDate"),LocalDate.parse(s)));
                        default -> throw new BadRequestException("Unsupported filter: "+k);
                    }
                } catch(java.time.format.DateTimeParseException ex) { throw new BadRequestException("Invalid date filter '"+k+"'"); }
                  catch(IllegalArgumentException ex) { throw new BadRequestException("Invalid UUID filter '"+k+"'"); }
            });
            if (!SecurityUtils.isPrivileged() && !SecurityUtils.hasAuthority("PERM_PROJECT_READ") && !SecurityUtils.hasAuthority("PERM_PROJECT_WRITE")) {
                UUID employeeId = currentEmployeeId();
                if (employeeId == null) return cb.disjunction();
                var memberSub = q.subquery(Long.class);
                var member = memberSub.from(com.gesmio.platform.projects.entity.ProjectMember.class);
                memberSub.select(cb.literal(1L)).where(cb.equal(member.get("projectId"), root.get("id")),
                        cb.equal(member.get("employeeId"), employeeId), cb.isNull(member.get("leftAt")));
                // Scoped roles are checked per project after the page query to avoid turning them into global JWT claims.
                var visible = new ArrayList<Predicate>();
                visible.add(cb.equal(root.get("ownerEmployeeId"), employeeId));
                visible.add(cb.exists(memberSub));
                var scopedIds = scopedAuthorization.allowedScopeIds("PROJECT", "PROJECT_READ");
                scopedIds.addAll(scopedAuthorization.allowedScopeIds("PROJECT", "PROJECT_WRITE"));
                if (!scopedIds.isEmpty()) visible.add(root.get("id").in(scopedIds));
                ps.add(cb.or(visible.toArray(new Predicate[0])));

            }
            return cb.and(ps.toArray(new Predicate[0]));
        };
        Page<Project> page=repository.findAll(spec,pageable); return PageResponse.of(page);
    }

    @Transactional(readOnly=true)
    public Project get(UUID id) {
        if(id==null) throw new BadRequestException("Project ID is required");
        Project project = repository.findById(id).orElseThrow(()->new ResourceNotFoundException("Project not found: "+id));
        if (!SecurityUtils.isPrivileged() && !SecurityUtils.hasAuthority("PERM_PROJECT_READ") && !SecurityUtils.hasAuthority("PERM_PROJECT_WRITE")) {
            UUID employeeId = currentEmployeeId();
            boolean owner = employeeId != null && employeeId.equals(project.getOwnerEmployeeId());
            boolean member = employeeId != null && memberRepository.existsByProjectIdAndEmployeeIdAndLeftAtIsNull(id, employeeId);
            boolean scopedRead = scopedAuthorization.hasPermission("PROJECT", id, "PROJECT_READ") || scopedAuthorization.hasPermission("PROJECT", id, "PROJECT_WRITE");
            if (!owner && !member && !scopedRead) throw new org.springframework.security.access.AccessDeniedException("You are not a member of this project");
        }
        return project;
    }

    public Project create(Project request) {
        if(request==null) throw new BadRequestException("Project request body is required");
        Project entity=new Project();
        entity.setProductId(request.getProductId()); entity.setCode(request.getCode()); entity.setName(request.getName());
        entity.setDescription(request.getDescription()); entity.setStatus(request.getStatus()==null?"PLANNED":request.getStatus());
        UUID employeeId = currentEmployeeId();
        entity.setOwnerEmployeeId(SecurityUtils.isPrivileged() ? request.getOwnerEmployeeId() : employeeId);
        if (!SecurityUtils.isPrivileged() && !SecurityUtils.hasAuthority("PERM_PROJECT_WRITE") && employeeId == null) throw new org.springframework.security.access.AccessDeniedException("An employee profile is required to create a project");
        entity.setStartDate(request.getStartDate()); entity.setEndDate(request.getEndDate());
        validate(entity);
        if(repository.existsByCode(entity.getCode())) throw new BadRequestException("Project code already exists");
        if(entity.getOwnerEmployeeId()!=null&&!employeeRepository.existsById(entity.getOwnerEmployeeId())) throw new BadRequestException("Project owner employee does not exist");
        entity.setCreatedBy(SecurityUtils.currentUserIdOrNull());
        Project saved=repository.save(entity); auditService.record("CREATE","projects",saved.getId(),"SUCCESS"); return saved;
    }

    public Project update(UUID id, Project patch) {
        if(patch==null) throw new BadRequestException("Project update body is required");
        assertWriteAccess(id);
        Project e=get(id);
        if(patch.getProductId()!=null)e.setProductId(patch.getProductId());
        if(patch.getCode()!=null)e.setCode(patch.getCode());
        if(patch.getName()!=null)e.setName(patch.getName());
        if(patch.getDescription()!=null)e.setDescription(patch.getDescription());
        if(patch.getStatus()!=null)e.setStatus(patch.getStatus());
        if(patch.getOwnerEmployeeId()!=null)e.setOwnerEmployeeId(patch.getOwnerEmployeeId());
        if(patch.getStartDate()!=null)e.setStartDate(patch.getStartDate());
        if(patch.getEndDate()!=null)e.setEndDate(patch.getEndDate());
        validate(e);
        if(!e.getCode().equalsIgnoreCase(get(id).getCode()) && repository.existsByCodeAndIdNot(e.getCode(),id)) throw new BadRequestException("Project code already exists");
        if(e.getOwnerEmployeeId()!=null&&!employeeRepository.existsById(e.getOwnerEmployeeId())) throw new BadRequestException("Project owner employee does not exist");
        Project saved=repository.save(e); auditService.record("UPDATE","projects",id,"SUCCESS"); return saved;
    }

    public void delete(UUID id) {
        assertWriteAccess(id);
        Project e=get(id);
        if(memberRepository.existsByProjectId(id)||milestoneRepository.existsByProjectId(id))
            throw new BadRequestException("Project cannot be deleted while project members or milestones exist");
        repository.delete(e); repository.flush(); auditService.record("DELETE","projects",id,"SUCCESS");
    }

    private void validate(Project p) {
        if(p.getCode()==null||p.getCode().isBlank())throw new BadRequestException("Project code is required");
        String c=p.getCode().trim().toUpperCase(Locale.ROOT);
        if(c.length()>255||!c.matches("^[A-Z0-9_-]+$"))throw new BadRequestException("Project code format is invalid");
        p.setCode(c);
        if(p.getName()==null||p.getName().isBlank())throw new BadRequestException("Project name is required");
        String n=p.getName().trim();if(n.length()>255)throw new BadRequestException("Project name must not exceed 255 characters");p.setName(n);
        if(p.getDescription()!=null){p.setDescription(p.getDescription().trim());if(p.getDescription().length()>5000)throw new BadRequestException("Description must not exceed 5000 characters");}
        p.setStatus(normalizeStatus(p.getStatus()));
        if(p.getStartDate()!=null&&p.getEndDate()!=null&&p.getEndDate().isBefore(p.getStartDate()))throw new BadRequestException("Project end date cannot be before start date");
    }
    private String normalizeStatus(String raw) {
        String s=raw==null?"":raw.trim().toUpperCase(Locale.ROOT);
        if(!STATUSES.contains(s))throw new BadRequestException("Invalid project status: "+raw);return s;
    }
}
