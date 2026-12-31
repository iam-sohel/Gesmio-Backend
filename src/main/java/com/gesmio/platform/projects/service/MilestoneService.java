package com.gesmio.platform.projects.service;

import com.gesmio.platform.audit.service.AuditService;
import com.gesmio.platform.common.dto.PageResponse;
import com.gesmio.platform.common.exception.BadRequestException;
import com.gesmio.platform.common.exception.ResourceNotFoundException;
import com.gesmio.platform.common.security.QueryRequestGuard;
import com.gesmio.platform.projects.entity.Milestone;
import com.gesmio.platform.projects.repository.MilestoneRepository;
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
public class MilestoneService {
    private static final Set<String> FILTERS=Set.of("projectId","name","dueDate","status");
    private static final Set<String> RESERVED=Set.of("page","size","sort");
    private static final Set<String> STATUSES=Set.of("PENDING","IN_PROGRESS","COMPLETED","CANCELLED");
    private final MilestoneRepository repository; private final ProjectRepository projectRepository; private final AuditService auditService; private final ProjectService projectService;
    public MilestoneService(MilestoneRepository repository,ProjectRepository projectRepository,AuditService auditService,ProjectService projectService){this.repository=repository;this.projectRepository=projectRepository;this.auditService=auditService;this.projectService=projectService;}

    @Transactional(readOnly=true)
    public PageResponse<Milestone> list(Map<String,String> filters,Pageable pageable){
        Map<String,String> safe=filters==null?Map.of():filters;QueryRequestGuard.validate(Milestone.class,safe,pageable);
        for(String k:safe.keySet())if(!RESERVED.contains(k)&&!FILTERS.contains(k))throw new BadRequestException("Filtering by '"+k+"' is not supported");
        Specification<Milestone> spec=(root,q,cb)->{var ps=new ArrayList<Predicate>();safe.forEach((k,v)->{
            if(RESERVED.contains(k))return;if(v==null||v.isBlank())throw new BadRequestException("Filter '"+k+"' cannot be empty");
            try{switch(k){case "projectId"->ps.add(cb.equal(root.get(k),UUID.fromString(v.trim())));case "name"->ps.add(cb.like(cb.lower(root.get("name")),"%"+v.trim().toLowerCase(Locale.ROOT)+"%"));case "dueDate"->ps.add(cb.equal(root.get("dueDate"),LocalDate.parse(v.trim())));case "status"->ps.add(cb.equal(root.get("status"),status(v)));default->throw new BadRequestException("Unsupported filter: "+k);}}
            catch(java.time.format.DateTimeParseException ex){throw new BadRequestException("dueDate must be yyyy-MM-dd");}catch(IllegalArgumentException ex){throw new BadRequestException("projectId must be a valid UUID");}
        });return cb.and(ps.toArray(new Predicate[0]));};
        String projectFilter = safe.get("projectId");
        if (!com.gesmio.platform.common.security.SecurityUtils.isPrivileged()
                && !com.gesmio.platform.common.security.SecurityUtils.hasAuthority("PERM_PROJECT_READ")
                && (projectFilter == null || projectFilter.isBlank()))
            throw new org.springframework.security.access.AccessDeniedException("A projectId filter is required for scoped milestone queries");
        if (projectFilter != null && !projectFilter.isBlank()) projectService.assertReadAccess(UUID.fromString(projectFilter.trim()));
        Page<Milestone> page=repository.findAll(spec,pageable);return PageResponse.of(page);
    }
    @Transactional(readOnly=true) public Milestone get(UUID id){if(id==null)throw new BadRequestException("Milestone ID is required");Milestone e=repository.findById(id).orElseThrow(()->new ResourceNotFoundException("Milestone not found: "+id));projectService.assertReadAccess(e.getProjectId());return e;}
    public Milestone create(Milestone request){if(request==null)throw new BadRequestException("Milestone request is required");projectService.assertWriteAccess(request.getProjectId());Milestone e=new Milestone();e.setProjectId(request.getProjectId());e.setName(request.getName());e.setDescription(request.getDescription());e.setDueDate(request.getDueDate());e.setStatus(request.getStatus()==null?"PENDING":request.getStatus());validate(e);Milestone saved=repository.save(e);auditService.record("CREATE","milestones",saved.getId(),"SUCCESS");return saved;}
    public Milestone update(UUID id,Milestone patch){if(patch==null)throw new BadRequestException("Milestone update is required");Milestone e=get(id);projectService.assertWriteAccess(e.getProjectId());if(patch.getProjectId()!=null){projectService.assertWriteAccess(patch.getProjectId());e.setProjectId(patch.getProjectId());}if(patch.getName()!=null)e.setName(patch.getName());if(patch.getDescription()!=null)e.setDescription(patch.getDescription());if(patch.getDueDate()!=null)e.setDueDate(patch.getDueDate());if(patch.getStatus()!=null)e.setStatus(patch.getStatus());validate(e);Milestone saved=repository.save(e);auditService.record("UPDATE","milestones",id,"SUCCESS");return saved;}
    public void delete(UUID id){Milestone e=get(id);projectService.assertWriteAccess(e.getProjectId());repository.delete(e);repository.flush();auditService.record("DELETE","milestones",id,"SUCCESS");}
    private void validate(Milestone e){if(e.getProjectId()==null||!projectRepository.existsById(e.getProjectId()))throw new BadRequestException("A valid project ID is required");if(e.getName()==null||e.getName().isBlank())throw new BadRequestException("Milestone name is required");e.setName(e.getName().trim());if(e.getName().length()>255)throw new BadRequestException("Milestone name must not exceed 255 characters");if(e.getDescription()!=null){e.setDescription(e.getDescription().trim());if(e.getDescription().length()>5000)throw new BadRequestException("Description must not exceed 5000 characters");}e.setStatus(status(e.getStatus()));}
    private String status(String raw){String s=raw==null?"":raw.trim().toUpperCase(Locale.ROOT);if(!STATUSES.contains(s))throw new BadRequestException("Invalid milestone status: "+raw);return s;}
}
