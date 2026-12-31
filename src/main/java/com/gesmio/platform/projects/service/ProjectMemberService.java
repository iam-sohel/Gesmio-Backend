package com.gesmio.platform.projects.service;

import com.gesmio.platform.audit.service.AuditService;
import com.gesmio.platform.common.dto.PageResponse;
import com.gesmio.platform.common.exception.BadRequestException;
import com.gesmio.platform.common.exception.ResourceNotFoundException;
import com.gesmio.platform.common.security.QueryRequestGuard;
import com.gesmio.platform.employees.repository.EmployeeRepository;
import com.gesmio.platform.projects.entity.ProjectMember;
import com.gesmio.platform.projects.repository.ProjectMemberRepository;
import com.gesmio.platform.projects.repository.ProjectRepository;
import jakarta.persistence.criteria.Predicate;
import java.time.Instant;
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
public class ProjectMemberService {
    private static final Set<String> FILTERS=Set.of("projectId","employeeId","memberRole","leftAt");
    private static final Set<String> RESERVED=Set.of("page","size","sort");
    private final ProjectMemberRepository repository;private final ProjectRepository projectRepository;private final EmployeeRepository employeeRepository;private final AuditService auditService;private final ProjectService projectService;
    public ProjectMemberService(ProjectMemberRepository repository,ProjectRepository projectRepository,EmployeeRepository employeeRepository,AuditService auditService,ProjectService projectService){this.repository=repository;this.projectRepository=projectRepository;this.employeeRepository=employeeRepository;this.auditService=auditService;this.projectService=projectService;}
    @Transactional(readOnly=true)
    public PageResponse<ProjectMember> list(Map<String,String> filters,Pageable pageable){Map<String,String> safe=filters==null?Map.of():filters;QueryRequestGuard.validate(ProjectMember.class,safe,pageable);for(String k:safe.keySet())if(!RESERVED.contains(k)&&!FILTERS.contains(k))throw new BadRequestException("Filtering by '"+k+"' is not supported");
        Specification<ProjectMember> spec=(root,q,cb)->{var ps=new ArrayList<Predicate>();safe.forEach((k,v)->{if(RESERVED.contains(k))return;if(v==null||v.isBlank())throw new BadRequestException("Filter '"+k+"' cannot be empty");try{switch(k){case "projectId","employeeId"->ps.add(cb.equal(root.get(k),UUID.fromString(v.trim())));case "memberRole"->ps.add(cb.equal(cb.lower(root.get("memberRole")),v.trim().toLowerCase(Locale.ROOT)));case "leftAt"->ps.add(cb.equal(root.get("leftAt"),Instant.parse(v.trim())));default->throw new BadRequestException("Unsupported filter: "+k);}}catch(java.time.format.DateTimeParseException ex){throw new BadRequestException("leftAt must be an ISO-8601 instant");}catch(IllegalArgumentException ex){throw new BadRequestException("UUID filter is invalid");}});return cb.and(ps.toArray(new Predicate[0]));};
        String projectFilter = safe.get("projectId");
        if (!com.gesmio.platform.common.security.SecurityUtils.isPrivileged()
                && !com.gesmio.platform.common.security.SecurityUtils.hasAuthority("PERM_PROJECT_READ")
                && (projectFilter == null || projectFilter.isBlank()))
            throw new org.springframework.security.access.AccessDeniedException("A projectId filter is required for scoped membership queries");
        if (projectFilter != null && !projectFilter.isBlank()) projectService.assertReadAccess(UUID.fromString(projectFilter.trim()));
        Page<ProjectMember> page=repository.findAll(spec,pageable);return PageResponse.of(page);}
    @Transactional(readOnly=true)public ProjectMember get(UUID id){if(id==null)throw new BadRequestException("Project member ID is required");ProjectMember e=repository.findById(id).orElseThrow(()->new ResourceNotFoundException("Project member not found: "+id));projectService.assertReadAccess(e.getProjectId());return e;}
    public ProjectMember create(ProjectMember request){if(request==null)throw new BadRequestException("Project member request is required");projectService.assertWriteAccess(request.getProjectId());validateRefs(request.getProjectId(),request.getEmployeeId());if(repository.existsByProjectIdAndEmployeeIdAndLeftAtIsNull(request.getProjectId(),request.getEmployeeId()))throw new BadRequestException("Employee is already an active member of this project");ProjectMember e=new ProjectMember();e.setProjectId(request.getProjectId());e.setEmployeeId(request.getEmployeeId());e.setMemberRole(normalizeRole(request.getMemberRole()));ProjectMember saved=repository.save(e);auditService.record("CREATE","project_members",saved.getId(),"SUCCESS");return saved;}
    public ProjectMember update(UUID id,ProjectMember patch){if(patch==null)throw new BadRequestException("Project member update is required");ProjectMember e=get(id);projectService.assertWriteAccess(e.getProjectId());UUID projectId=patch.getProjectId()==null?e.getProjectId():patch.getProjectId();UUID employeeId=patch.getEmployeeId()==null?e.getEmployeeId():patch.getEmployeeId();projectService.assertWriteAccess(projectId);validateRefs(projectId,employeeId);if(patch.getLeftAt()!=null&&patch.getLeftAt().isBefore(e.getJoinedAt()))throw new BadRequestException("Left-at time cannot be before joined-at time");boolean active=patch.getLeftAt()==null&&e.getLeftAt()==null;boolean changed=!projectId.equals(e.getProjectId())||!employeeId.equals(e.getEmployeeId());if(active&&changed&&repository.existsByProjectIdAndEmployeeIdAndLeftAtIsNullAndIdNot(projectId,employeeId,id))throw new BadRequestException("Employee is already an active member of this project");e.setProjectId(projectId);e.setEmployeeId(employeeId);if(patch.getMemberRole()!=null)e.setMemberRole(normalizeRole(patch.getMemberRole()));if(patch.getLeftAt()!=null)e.setLeftAt(patch.getLeftAt());ProjectMember saved=repository.save(e);auditService.record("UPDATE","project_members",id,"SUCCESS");return saved;}
    public void delete(UUID id){ProjectMember e=get(id);projectService.assertWriteAccess(e.getProjectId());if(e.getLeftAt()==null)e.setLeftAt(Instant.now());else throw new BadRequestException("Project membership has already ended");ProjectMember saved=repository.save(e);auditService.record("REMOVE_MEMBER","project_members",saved.getId(),"SUCCESS");}
    private void validateRefs(UUID projectId,UUID employeeId){if(projectId==null||!projectRepository.existsById(projectId))throw new BadRequestException("A valid project ID is required");if(employeeId==null||!employeeRepository.existsById(employeeId))throw new BadRequestException("A valid employee ID is required");}
    private String normalizeRole(String role){if(role==null)return null;String v=role.trim();if(v.isEmpty())return null;if(v.length()>255)throw new BadRequestException("Member role must not exceed 255 characters");return v;}
}
