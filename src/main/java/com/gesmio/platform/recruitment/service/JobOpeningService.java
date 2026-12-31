package com.gesmio.platform.recruitment.service;

import com.gesmio.platform.audit.service.AuditService;
import com.gesmio.platform.common.dto.PageResponse;
import com.gesmio.platform.common.exception.BadRequestException;
import com.gesmio.platform.common.exception.ResourceNotFoundException;
import com.gesmio.platform.common.security.QueryRequestGuard;
import com.gesmio.platform.common.security.SecurityUtils;
import com.gesmio.platform.recruitment.entity.JobOpening;
import com.gesmio.platform.recruitment.repository.JobApplicationRepository;
import com.gesmio.platform.recruitment.repository.JobOpeningRepository;
import java.time.LocalDate;
import java.util.*;
import jakarta.persistence.criteria.Predicate;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional
public class JobOpeningService {
    private final JobOpeningRepository repository;
    private final JobApplicationRepository jobApplicationRepository;
    private final AuditService auditService;

    public JobOpeningService(
            JobOpeningRepository repository,
            JobApplicationRepository jobApplicationRepository,
            AuditService auditService) {
        this.repository = repository;
        this.jobApplicationRepository = jobApplicationRepository;
        this.auditService = auditService;
    }

    @Transactional(readOnly=true)
    public PageResponse<JobOpening> list(Map<String,String> filters, Pageable pageable) {
        Map<String,String> safe = filters == null ? Collections.emptyMap() : filters;
        QueryRequestGuard.validate(JobOpening.class, safe, pageable);
        Set<String> allowed = Set.of("departmentId", "hiringManagerId", "title", "status", "employmentType");
        for (String key : safe.keySet()) if (!Set.of("page","size","sort").contains(key) && !allowed.contains(key)) throw bad("Filtering by '"+key+"' is not supported");
        pageable.getSort().forEach(order -> { if (!allowed.contains(order.getProperty())) throw bad("Sorting by '"+order.getProperty()+"' is not supported"); });
        Specification<JobOpening> spec=(root,query,cb)->{ List<Predicate> ps=new ArrayList<>(); safe.forEach((k,v)->{ if (Set.of("page","size","sort").contains(k)) return; if(v==null || v.isBlank()) throw bad("Filter '"+k+"' cannot be blank"); ps.add(cb.equal(root.get(k), filterValue(k,v))); }); return cb.and(ps.toArray(new Predicate[0])); };
        Page<JobOpening> page=repository.findAll(spec,pageable); return PageResponse.of(page);
    }
    @Transactional(readOnly=true)
    public JobOpening get(UUID id) { if(id==null) throw bad("id is required"); return repository.findById(id).orElseThrow(()->new ResourceNotFoundException("JobOpening not found: "+id)); }
    public JobOpening create(JobOpening entity) {
        if(entity==null) throw bad("Request body is required");
        entity.setCreatedBy(SecurityUtils.currentUserId());
        entity.setTitle(required(entity.getTitle(), "title")); entity.setStatus(status(entity.getStatus(), Set.of("OPEN","CLOSED","ON_HOLD","CANCELLED"), "job opening status"));
        entity.setDescription(clean(entity.getDescription())); entity.setEmploymentType(clean(entity.getEmploymentType()));
        if (entity.getClosingDate()!=null && entity.getClosingDate().isBefore(LocalDate.now())) throw bad("closingDate cannot be in the past");
        JobOpening saved=repository.save(entity); auditService.record("CREATE","JobOpening",saved.getId(),"SUCCESS"); return saved;
    }
    public JobOpening update(UUID id, JobOpening patch) {
        if(patch==null) throw bad("Request body is required"); JobOpening existing=get(id); assertCanManage(existing);
        if (patch.getDepartmentId()!=null) existing.setDepartmentId(patch.getDepartmentId());
        if (patch.getHiringManagerId()!=null) existing.setHiringManagerId(patch.getHiringManagerId());
        if (patch.getTitle()!=null) existing.setTitle(required(patch.getTitle(), "title"));
        if (patch.getDescription()!=null) existing.setDescription(clean(patch.getDescription()));
        if (patch.getEmploymentType()!=null) existing.setEmploymentType(clean(patch.getEmploymentType()));
        if (patch.getStatus()!=null) existing.setStatus(status(patch.getStatus(), Set.of("OPEN","CLOSED","ON_HOLD","CANCELLED"), "job opening status"));
        if (patch.getClosingDate()!=null) { if (patch.getClosingDate().isBefore(LocalDate.now())) throw bad("closingDate cannot be in the past"); existing.setClosingDate(patch.getClosingDate()); }
        JobOpening saved=repository.save(existing); auditService.record("UPDATE","JobOpening",id,"SUCCESS"); return saved;
    }
    public void delete(UUID id) { JobOpening existing=get(id); assertCanManage(existing); if(jobApplicationRepository.existsByJobOpeningId(id)) throw bad("Job opening has applications and cannot be deleted"); repository.delete(existing); repository.flush(); auditService.record("DELETE","JobOpening",id,"SUCCESS"); }
    private static void assertCanManage(JobOpening opening) {
        if (!SecurityUtils.isPrivileged() && (opening.getCreatedBy() == null || !opening.getCreatedBy().equals(SecurityUtils.currentUserId()))) {
            throw new org.springframework.security.access.AccessDeniedException("You can manage only job openings you created");
        }
    }
    private static BadRequestException bad(String message) { return new BadRequestException(message); }
    private static String required(String value,String field) { if(value==null || value.trim().isEmpty()) throw bad(field+" is required"); return value.trim(); }
    private static String clean(String value) { return value==null?null:value.trim(); }
    private static String email(String value) { String v=required(value,"email").toLowerCase(Locale.ROOT); if(!v.matches("^[A-Z0-9._%+-]+@[A-Z0-9.-]+\\.[A-Z]{2,}$")) throw bad("email format is invalid"); return v; }
    private static String status(String value,Set<String> allowed,String field) { String v=required(value,field).toUpperCase(Locale.ROOT); if(!allowed.contains(v)) throw bad("Invalid "+field+": "+v); return v; }
    private static Object filterValue(String field,String value) { try { if(field.endsWith("Id")) return UUID.fromString(value); return value; } catch(IllegalArgumentException ex) { throw bad("Invalid UUID for filter '"+field+"'"); } }
    private static void validateDates(LocalDate offered,LocalDate deadline) { if(offered!=null && deadline!=null && deadline.isBefore(offered)) throw bad("responseDeadline cannot be before offeredAt"); }
    private static void requireExists(org.springframework.data.jpa.repository.JpaRepository<?,UUID> repo,UUID id,String label) { if(id==null || !repo.existsById(id)) throw bad(label+" does not exist"); }
}
