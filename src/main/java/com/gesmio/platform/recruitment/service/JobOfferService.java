package com.gesmio.platform.recruitment.service;

import com.gesmio.platform.audit.service.AuditService;
import com.gesmio.platform.common.dto.PageResponse;
import com.gesmio.platform.common.exception.BadRequestException;
import com.gesmio.platform.common.exception.ResourceNotFoundException;
import com.gesmio.platform.common.security.QueryRequestGuard;
import com.gesmio.platform.common.security.SecurityUtils;
import com.gesmio.platform.recruitment.entity.JobOffer;
import com.gesmio.platform.recruitment.repository.JobOfferRepository;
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
public class JobOfferService {
    private final JobOfferRepository repository;
    private final AuditService auditService;
    private final JobApplicationRepository applicationRepository;

    public JobOfferService(JobOfferRepository repository, AuditService auditService, JobApplicationRepository applicationRepository) {
        this.repository=repository; this.auditService=auditService;
        this.applicationRepository=applicationRepository;
    }

    @Transactional(readOnly=true)
    public PageResponse<JobOffer> list(Map<String,String> filters, Pageable pageable) {
        Map<String,String> safe = filters == null ? Collections.emptyMap() : filters;
        QueryRequestGuard.validate(JobOffer.class, safe, pageable);
        Set<String> allowed = Set.of("jobApplicationId", "offerStatus");
        for (String key : safe.keySet()) if (!Set.of("page","size","sort").contains(key) && !allowed.contains(key)) throw bad("Filtering by '"+key+"' is not supported");
        pageable.getSort().forEach(order -> { if (!allowed.contains(order.getProperty())) throw bad("Sorting by '"+order.getProperty()+"' is not supported"); });
        Specification<JobOffer> spec=(root,query,cb)->{ List<Predicate> ps=new ArrayList<>(); safe.forEach((k,v)->{ if (Set.of("page","size","sort").contains(k)) return; if(v==null || v.isBlank()) throw bad("Filter '"+k+"' cannot be blank"); ps.add(cb.equal(root.get(k), filterValue(k,v))); }); return cb.and(ps.toArray(new Predicate[0])); };
        Page<JobOffer> page=repository.findAll(spec,pageable); return PageResponse.of(page);
    }
    @Transactional(readOnly=true)
    public JobOffer get(UUID id) { if(id==null) throw bad("id is required"); return repository.findById(id).orElseThrow(()->new ResourceNotFoundException("JobOffer not found: "+id)); }
    public JobOffer create(JobOffer entity) {
        if(entity==null) throw bad("Request body is required");
        requireExists(applicationRepository, entity.getJobApplicationId(), "Job application");
        if (repository.existsByJobApplicationId(entity.getJobApplicationId())) throw bad("An offer already exists for this job application");
        entity.setOfferStatus(status(entity.getOfferStatus(), Set.of("DRAFT","SENT","ACCEPTED","REJECTED","WITHDRAWN","EXPIRED"), "offer status"));
        validateDates(entity.getOfferedAt(), entity.getResponseDeadline());
        JobOffer saved=repository.save(entity); auditService.record("CREATE","JobOffer",saved.getId(),"SUCCESS"); return saved;
    }
    public JobOffer update(UUID id, JobOffer patch) {
        if(patch==null) throw bad("Request body is required"); JobOffer existing=get(id);
        if (patch.getJobApplicationId()!=null && !patch.getJobApplicationId().equals(existing.getJobApplicationId())) throw bad("jobApplicationId cannot be changed");
        if (patch.getOfferStatus()!=null) existing.setOfferStatus(status(patch.getOfferStatus(), Set.of("DRAFT","SENT","ACCEPTED","REJECTED","WITHDRAWN","EXPIRED"), "offer status"));
        if (patch.getOfferedAt()!=null) existing.setOfferedAt(patch.getOfferedAt()); if (patch.getResponseDeadline()!=null) existing.setResponseDeadline(patch.getResponseDeadline());
        validateDates(existing.getOfferedAt(), existing.getResponseDeadline());
        JobOffer saved=repository.save(existing); auditService.record("UPDATE","JobOffer",id,"SUCCESS"); return saved;
    }
    public void delete(UUID id) { JobOffer existing=get(id);  repository.delete(existing); repository.flush(); auditService.record("DELETE","JobOffer",id,"SUCCESS"); }
    private static BadRequestException bad(String message) { return new BadRequestException(message); }
    private static String required(String value,String field) { if(value==null || value.trim().isEmpty()) throw bad(field+" is required"); return value.trim(); }
    private static String clean(String value) { return value==null?null:value.trim(); }
    private static String email(String value) { String v=required(value,"email").toLowerCase(Locale.ROOT); if(!v.matches("^[A-Z0-9._%+-]+@[A-Z0-9.-]+\\.[A-Z]{2,}$")) throw bad("email format is invalid"); return v; }
    private static String status(String value,Set<String> allowed,String field) { String v=required(value,field).toUpperCase(Locale.ROOT); if(!allowed.contains(v)) throw bad("Invalid "+field+": "+v); return v; }
    private static Object filterValue(String field,String value) { try { if(field.endsWith("Id")) return UUID.fromString(value); return value; } catch(IllegalArgumentException ex) { throw bad("Invalid UUID for filter '"+field+"'"); } }
    private static void validateDates(LocalDate offered,LocalDate deadline) { if(offered!=null && deadline!=null && deadline.isBefore(offered)) throw bad("responseDeadline cannot be before offeredAt"); }
    private static void requireExists(org.springframework.data.jpa.repository.JpaRepository<?,UUID> repo,UUID id,String label) { if(id==null || !repo.existsById(id)) throw bad(label+" does not exist"); }
}
