package com.gesmio.platform.recruitment.service;

import com.gesmio.platform.audit.service.AuditService;
import com.gesmio.platform.common.dto.PageResponse;
import com.gesmio.platform.common.exception.BadRequestException;
import com.gesmio.platform.common.exception.ResourceNotFoundException;
import com.gesmio.platform.common.security.QueryRequestGuard;
import com.gesmio.platform.common.security.SecurityUtils;
import com.gesmio.platform.recruitment.entity.Interview;
import com.gesmio.platform.recruitment.repository.InterviewFeedbackRepository;
import com.gesmio.platform.recruitment.repository.InterviewRepository;
import java.time.LocalDate;
import java.util.*;
import jakarta.persistence.criteria.Predicate;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import com.gesmio.platform.recruitment.repository.JobApplicationRepository;

@Service
@Transactional
public class InterviewService {
    private final InterviewRepository repository;
    private final AuditService auditService;
    private final InterviewFeedbackRepository interviewFeedbackRepository;
    private final JobApplicationRepository applicationRepository;

    public InterviewService(InterviewRepository repository, AuditService auditService, JobApplicationRepository applicationRepository, InterviewFeedbackRepository interviewFeedbackRepository) {
        this.repository=repository; this.auditService=auditService;
        this.applicationRepository=applicationRepository; this.interviewFeedbackRepository=interviewFeedbackRepository;
    }

    @Transactional(readOnly=true)
    public PageResponse<Interview> list(Map<String,String> filters, Pageable pageable) {
        Map<String,String> safe = filters == null ? Collections.emptyMap() : filters;
        QueryRequestGuard.validate(Interview.class, safe, pageable);
        Set<String> allowed = Set.of("jobApplicationId", "status", "interviewType");
        for (String key : safe.keySet()) if (!Set.of("page","size","sort").contains(key) && !allowed.contains(key)) throw bad("Filtering by '"+key+"' is not supported");
        pageable.getSort().forEach(order -> { if (!allowed.contains(order.getProperty())) throw bad("Sorting by '"+order.getProperty()+"' is not supported"); });
        Specification<Interview> spec=(root,query,cb)->{ List<Predicate> ps=new ArrayList<>(); safe.forEach((k,v)->{ if (Set.of("page","size","sort").contains(k)) return; if(v==null || v.isBlank()) throw bad("Filter '"+k+"' cannot be blank"); ps.add(cb.equal(root.get(k), filterValue(k,v))); }); return cb.and(ps.toArray(new Predicate[0])); };
        Page<Interview> page=repository.findAll(spec,pageable); return PageResponse.of(page);
    }
    @Transactional(readOnly=true)
    public Interview get(UUID id) { if(id==null) throw bad("id is required"); return repository.findById(id).orElseThrow(()->new ResourceNotFoundException("Interview not found: "+id)); }
    public Interview create(Interview entity) {
        if(entity==null) throw bad("Request body is required");
        requireExists(applicationRepository, entity.getJobApplicationId(), "Job application");
        entity.setInterviewType(clean(entity.getInterviewType())); entity.setStatus(status(entity.getStatus(), Set.of("SCHEDULED","COMPLETED","CANCELLED","RESCHEDULED"), "interview status"));
        if (entity.getScheduledAt()==null) throw bad("scheduledAt is required");
        Interview saved=repository.save(entity); auditService.record("CREATE","Interview",saved.getId(),"SUCCESS"); return saved;
    }
    public Interview update(UUID id, Interview patch) {
        if(patch==null) throw bad("Request body is required"); Interview existing=get(id);
        if (patch.getJobApplicationId()!=null && !patch.getJobApplicationId().equals(existing.getJobApplicationId())) throw bad("jobApplicationId cannot be changed");
        if (patch.getInterviewType()!=null) existing.setInterviewType(clean(patch.getInterviewType()));
        if (patch.getScheduledAt()!=null) existing.setScheduledAt(patch.getScheduledAt());
        if (patch.getStatus()!=null) existing.setStatus(status(patch.getStatus(), Set.of("SCHEDULED","COMPLETED","CANCELLED","RESCHEDULED"), "interview status"));
        Interview saved=repository.save(existing); auditService.record("UPDATE","Interview",id,"SUCCESS"); return saved;
    }
    public void delete(UUID id) { Interview existing=get(id); if(interviewFeedbackRepository.existsByInterviewId(id)) throw bad("Interview has feedback and cannot be deleted"); repository.delete(existing); repository.flush(); auditService.record("DELETE","Interview",id,"SUCCESS"); }
    private static BadRequestException bad(String message) { return new BadRequestException(message); }
    private static String required(String value,String field) { if(value==null || value.trim().isEmpty()) throw bad(field+" is required"); return value.trim(); }
    private static String clean(String value) { return value==null?null:value.trim(); }
    private static String email(String value) { String v=required(value,"email").toLowerCase(Locale.ROOT); if(!v.matches("^[A-Z0-9._%+-]+@[A-Z0-9.-]+\\.[A-Z]{2,}$")) throw bad("email format is invalid"); return v; }
    private static String status(String value,Set<String> allowed,String field) { String v=required(value,field).toUpperCase(Locale.ROOT); if(!allowed.contains(v)) throw bad("Invalid "+field+": "+v); return v; }
    private static Object filterValue(String field,String value) { try { if(field.endsWith("Id")) return UUID.fromString(value); return value; } catch(IllegalArgumentException ex) { throw bad("Invalid UUID for filter '"+field+"'"); } }
    private static void validateDates(LocalDate offered,LocalDate deadline) { if(offered!=null && deadline!=null && deadline.isBefore(offered)) throw bad("responseDeadline cannot be before offeredAt"); }
    private static void requireExists(org.springframework.data.jpa.repository.JpaRepository<?,UUID> repo,UUID id,String label) { if(id==null || !repo.existsById(id)) throw bad(label+" does not exist"); }
}
