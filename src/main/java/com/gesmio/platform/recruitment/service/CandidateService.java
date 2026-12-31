package com.gesmio.platform.recruitment.service;

import com.gesmio.platform.audit.service.AuditService;
import com.gesmio.platform.common.dto.PageResponse;
import com.gesmio.platform.common.exception.BadRequestException;
import com.gesmio.platform.common.exception.ResourceNotFoundException;
import com.gesmio.platform.common.security.QueryRequestGuard;
import com.gesmio.platform.common.security.SecurityUtils;
import com.gesmio.platform.recruitment.entity.Candidate;
import com.gesmio.platform.recruitment.repository.JobApplicationRepository;
import com.gesmio.platform.recruitment.repository.CandidateDocumentRepository;
import com.gesmio.platform.recruitment.repository.CandidateRepository;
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
public class CandidateService {
    private final CandidateRepository repository;
    private final AuditService auditService;
    private final CandidateDocumentRepository candidateDocumentRepository;
    private final JobApplicationRepository jobApplicationRepository;

    public CandidateService(CandidateRepository repository, AuditService auditService, CandidateDocumentRepository candidateDocumentRepository, JobApplicationRepository jobApplicationRepository) {
        this.repository=repository; this.auditService=auditService; this.candidateDocumentRepository=candidateDocumentRepository; this.jobApplicationRepository=jobApplicationRepository;
    }

    @Transactional(readOnly=true)
    public PageResponse<Candidate> list(Map<String,String> filters, Pageable pageable) {
        Map<String,String> safe = filters == null ? Collections.emptyMap() : filters;
        QueryRequestGuard.validate(Candidate.class, safe, pageable);
        Set<String> allowed = Set.of("fullName", "email", "phone");
        for (String key : safe.keySet()) if (!Set.of("page","size","sort").contains(key) && !allowed.contains(key)) throw bad("Filtering by '"+key+"' is not supported");
        pageable.getSort().forEach(order -> { if (!allowed.contains(order.getProperty())) throw bad("Sorting by '"+order.getProperty()+"' is not supported"); });
        Specification<Candidate> spec=(root,query,cb)->{ List<Predicate> ps=new ArrayList<>(); safe.forEach((k,v)->{ if (Set.of("page","size","sort").contains(k)) return; if(v==null || v.isBlank()) throw bad("Filter '"+k+"' cannot be blank"); ps.add(cb.equal(root.get(k), filterValue(k,v))); }); return cb.and(ps.toArray(new Predicate[0])); };
        Page<Candidate> page=repository.findAll(spec,pageable); return PageResponse.of(page);
    }
    @Transactional(readOnly=true)
    public Candidate get(UUID id) { if(id==null) throw bad("id is required"); return repository.findById(id).orElseThrow(()->new ResourceNotFoundException("Candidate not found: "+id)); }
    public Candidate create(Candidate entity) {
        if(entity==null) throw bad("Request body is required");
        entity.setFullName(required(entity.getFullName(), "fullName"));
        entity.setEmail(email(entity.getEmail()));
        if (repository.existsByEmailIgnoreCase(entity.getEmail())) throw bad("Candidate email already exists");
        entity.setPhone(clean(entity.getPhone())); entity.setCurrentLocation(clean(entity.getCurrentLocation()));
        Candidate saved=repository.save(entity); auditService.record("CREATE","Candidate",saved.getId(),"SUCCESS"); return saved;
    }
    public Candidate update(UUID id, Candidate patch) {
        if(patch==null) throw bad("Request body is required"); Candidate existing=get(id);
        existing.setFullName(required(patch.getFullName(), "fullName"));
        String updatedEmail=email(patch.getEmail()); if (!updatedEmail.equalsIgnoreCase(existing.getEmail()) && repository.existsByEmailIgnoreCase(updatedEmail)) throw bad("Candidate email already exists"); existing.setEmail(updatedEmail); existing.setPhone(clean(patch.getPhone())); existing.setCurrentLocation(clean(patch.getCurrentLocation()));
        Candidate saved=repository.save(existing); auditService.record("UPDATE","Candidate",id,"SUCCESS"); return saved;
    }
    public void delete(UUID id) { Candidate existing=get(id); if(candidateDocumentRepository.existsByCandidateId(id) || jobApplicationRepository.existsByCandidateId(id)) throw bad("Candidate has documents or job applications and cannot be deleted"); repository.delete(existing); repository.flush(); auditService.record("DELETE","Candidate",id,"SUCCESS"); }
    private static BadRequestException bad(String message) { return new BadRequestException(message); }
    private static String required(String value,String field) { if(value==null || value.trim().isEmpty()) throw bad(field+" is required"); return value.trim(); }
    private static String clean(String value) { return value==null?null:value.trim(); }
    private static String email(String value) { String v=required(value,"email").toLowerCase(Locale.ROOT); if(!v.matches("^[A-Z0-9._%+-]+@[A-Z0-9.-]+\\.[A-Z]{2,}$")) throw bad("email format is invalid"); return v; }
    private static String status(String value,Set<String> allowed,String field) { String v=required(value,field).toUpperCase(Locale.ROOT); if(!allowed.contains(v)) throw bad("Invalid "+field+": "+v); return v; }
    private static Object filterValue(String field,String value) { try { if(field.endsWith("Id")) return UUID.fromString(value); return value; } catch(IllegalArgumentException ex) { throw bad("Invalid UUID for filter '"+field+"'"); } }
    private static void validateDates(LocalDate offered,LocalDate deadline) { if(offered!=null && deadline!=null && deadline.isBefore(offered)) throw bad("responseDeadline cannot be before offeredAt"); }
    private static void requireExists(org.springframework.data.jpa.repository.JpaRepository<?,UUID> repo,UUID id,String label) { if(id==null || !repo.existsById(id)) throw bad(label+" does not exist"); }
}
