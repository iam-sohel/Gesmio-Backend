package com.gesmio.platform.recruitment.service;

import com.gesmio.platform.audit.service.AuditService;
import com.gesmio.platform.common.dto.PageResponse;
import com.gesmio.platform.common.exception.BadRequestException;
import com.gesmio.platform.common.exception.ResourceNotFoundException;
import com.gesmio.platform.common.security.QueryRequestGuard;
import com.gesmio.platform.common.security.SecurityUtils;
import com.gesmio.platform.recruitment.entity.JobApplication;
import com.gesmio.platform.recruitment.repository.JobOfferRepository;
import com.gesmio.platform.recruitment.repository.InterviewRepository;
import com.gesmio.platform.recruitment.repository.JobApplicationRepository;
import java.time.LocalDate;
import java.util.*;
import jakarta.persistence.criteria.Predicate;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import com.gesmio.platform.recruitment.repository.CandidateRepository;
import com.gesmio.platform.recruitment.repository.JobOpeningRepository;

@Service
@Transactional
public class JobApplicationService {
    private final JobApplicationRepository repository;
    private final AuditService auditService;
    private final InterviewRepository interviewRepository;
    private final JobOfferRepository jobOfferRepository;
    private final CandidateRepository candidateRepository;
    private final JobOpeningRepository jobOpeningRepository;

    public JobApplicationService(JobApplicationRepository repository, AuditService auditService, CandidateRepository candidateRepository, JobOpeningRepository jobOpeningRepository, InterviewRepository interviewRepository, JobOfferRepository jobOfferRepository) {
        this.repository=repository; this.auditService=auditService;
        this.candidateRepository=candidateRepository;
        this.jobOpeningRepository=jobOpeningRepository; this.interviewRepository=interviewRepository; this.jobOfferRepository=jobOfferRepository;
    }

    @Transactional(readOnly=true)
    public PageResponse<JobApplication> list(Map<String,String> filters, Pageable pageable) {
        Map<String,String> safe = filters == null ? Collections.emptyMap() : filters;
        QueryRequestGuard.validate(JobApplication.class, safe, pageable);
        Set<String> allowed = Set.of("candidateId", "jobOpeningId", "status");
        for (String key : safe.keySet()) if (!Set.of("page","size","sort").contains(key) && !allowed.contains(key)) throw bad("Filtering by '"+key+"' is not supported");
        pageable.getSort().forEach(order -> { if (!allowed.contains(order.getProperty())) throw bad("Sorting by '"+order.getProperty()+"' is not supported"); });
        Specification<JobApplication> spec=(root,query,cb)->{ List<Predicate> ps=new ArrayList<>(); safe.forEach((k,v)->{ if (Set.of("page","size","sort").contains(k)) return; if(v==null || v.isBlank()) throw bad("Filter '"+k+"' cannot be blank"); ps.add(cb.equal(root.get(k), filterValue(k,v))); }); return cb.and(ps.toArray(new Predicate[0])); };
        Page<JobApplication> page=repository.findAll(spec,pageable); return PageResponse.of(page);
    }
    @Transactional(readOnly=true)
    public JobApplication get(UUID id) { if(id==null) throw bad("id is required"); return repository.findById(id).orElseThrow(()->new ResourceNotFoundException("JobApplication not found: "+id)); }
    public JobApplication create(JobApplication entity) {
        if(entity==null) throw bad("Request body is required");
        requireExists(candidateRepository, entity.getCandidateId(), "Candidate"); requireExists(jobOpeningRepository, entity.getJobOpeningId(), "Job opening");
        if (!"OPEN".equalsIgnoreCase(jobOpeningRepository.findById(entity.getJobOpeningId()).orElseThrow().getStatus())) throw bad("Applications are accepted only for OPEN job openings");
        if (repository.existsByCandidateIdAndJobOpeningId(entity.getCandidateId(), entity.getJobOpeningId())) throw bad("Candidate has already applied for this job opening");
        entity.setStatus(status(entity.getStatus(), Set.of("APPLIED","SCREENING","SHORTLISTED","REJECTED","WITHDRAWN","HIRED"), "application status"));
        JobApplication saved=repository.save(entity); auditService.record("CREATE","JobApplication",saved.getId(),"SUCCESS"); return saved;
    }
    public JobApplication update(UUID id, JobApplication patch) {
        if(patch==null) throw bad("Request body is required"); JobApplication existing=get(id);
        if (patch.getCandidateId()!=null && !patch.getCandidateId().equals(existing.getCandidateId())) throw bad("candidateId cannot be changed");
        if (patch.getJobOpeningId()!=null && !patch.getJobOpeningId().equals(existing.getJobOpeningId())) throw bad("jobOpeningId cannot be changed");
        if (patch.getStatus()!=null) existing.setStatus(status(patch.getStatus(), Set.of("APPLIED","SCREENING","SHORTLISTED","REJECTED","WITHDRAWN","HIRED"), "application status"));
        JobApplication saved=repository.save(existing); auditService.record("UPDATE","JobApplication",id,"SUCCESS"); return saved;
    }
    public void delete(UUID id) { JobApplication existing=get(id); if(interviewRepository.existsByJobApplicationId(id) || jobOfferRepository.existsByJobApplicationId(id)) throw bad("Job application has interviews or an offer and cannot be deleted"); repository.delete(existing); repository.flush(); auditService.record("DELETE","JobApplication",id,"SUCCESS"); }
    private static BadRequestException bad(String message) { return new BadRequestException(message); }
    private static String required(String value,String field) { if(value==null || value.trim().isEmpty()) throw bad(field+" is required"); return value.trim(); }
    private static String clean(String value) { return value==null?null:value.trim(); }
    private static String email(String value) { String v=required(value,"email").toLowerCase(Locale.ROOT); if(!v.matches("^[A-Z0-9._%+-]+@[A-Z0-9.-]+\\.[A-Z]{2,}$")) throw bad("email format is invalid"); return v; }
    private static String status(String value,Set<String> allowed,String field) { String v=required(value,field).toUpperCase(Locale.ROOT); if(!allowed.contains(v)) throw bad("Invalid "+field+": "+v); return v; }
    private static Object filterValue(String field,String value) { try { if(field.endsWith("Id")) return UUID.fromString(value); return value; } catch(IllegalArgumentException ex) { throw bad("Invalid UUID for filter '"+field+"'"); } }
    private static void validateDates(LocalDate offered,LocalDate deadline) { if(offered!=null && deadline!=null && deadline.isBefore(offered)) throw bad("responseDeadline cannot be before offeredAt"); }
    private static void requireExists(org.springframework.data.jpa.repository.JpaRepository<?,UUID> repo,UUID id,String label) { if(id==null || !repo.existsById(id)) throw bad(label+" does not exist"); }
}
