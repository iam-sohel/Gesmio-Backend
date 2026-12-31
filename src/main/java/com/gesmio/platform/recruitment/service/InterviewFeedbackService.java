package com.gesmio.platform.recruitment.service;

import com.gesmio.platform.audit.service.AuditService;
import com.gesmio.platform.common.dto.PageResponse;
import com.gesmio.platform.common.exception.BadRequestException;
import com.gesmio.platform.common.exception.ResourceNotFoundException;
import com.gesmio.platform.common.security.QueryRequestGuard;
import com.gesmio.platform.common.security.SecurityUtils;
import com.gesmio.platform.recruitment.entity.InterviewFeedback;
import com.gesmio.platform.recruitment.repository.InterviewFeedbackRepository;
import java.time.LocalDate;
import java.util.*;
import jakarta.persistence.criteria.Predicate;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import com.gesmio.platform.recruitment.repository.InterviewRepository;

@Service
@Transactional
public class InterviewFeedbackService {
    private final InterviewFeedbackRepository repository;
    private final AuditService auditService;
    private final InterviewRepository interviewRepository;

    public InterviewFeedbackService(InterviewFeedbackRepository repository, AuditService auditService, InterviewRepository interviewRepository) {
        this.repository=repository; this.auditService=auditService;
        this.interviewRepository=interviewRepository;
    }

    @Transactional(readOnly=true)
    public PageResponse<InterviewFeedback> list(Map<String,String> filters, Pageable pageable) {
        Map<String,String> safe = filters == null ? Collections.emptyMap() : filters;
        QueryRequestGuard.validate(InterviewFeedback.class, safe, pageable);
        Set<String> allowed = Set.of("interviewId", "interviewerUserId", "recommendation");
        for (String key : safe.keySet()) if (!Set.of("page","size","sort").contains(key) && !allowed.contains(key)) throw bad("Filtering by '"+key+"' is not supported");
        pageable.getSort().forEach(order -> { if (!allowed.contains(order.getProperty())) throw bad("Sorting by '"+order.getProperty()+"' is not supported"); });
        Specification<InterviewFeedback> spec=(root,query,cb)->{ List<Predicate> ps=new ArrayList<>();
            if (!SecurityUtils.isPrivileged()) ps.add(cb.equal(root.get("interviewerUserId"), SecurityUtils.currentUserId()));
            safe.forEach((k,v)->{ if (Set.of("page","size","sort").contains(k)) return; if(v==null || v.isBlank()) throw bad("Filter '"+k+"' cannot be blank"); ps.add(cb.equal(root.get(k), filterValue(k,v))); }); return cb.and(ps.toArray(new Predicate[0])); };
        Page<InterviewFeedback> page=repository.findAll(spec,pageable); return PageResponse.of(page);
    }
    @Transactional(readOnly=true)
    public InterviewFeedback get(UUID id) { if(id==null) throw bad("id is required"); InterviewFeedback feedback=repository.findById(id).orElseThrow(()->new ResourceNotFoundException("InterviewFeedback not found: "+id)); assertCanManage(feedback); return feedback; }
    public InterviewFeedback create(InterviewFeedback entity) {
        if(entity==null) throw bad("Request body is required");
        requireExists(interviewRepository, entity.getInterviewId(), "Interview");
        UUID actor = SecurityUtils.currentUserId();
        entity.setInterviewerUserId(actor);
        if (repository.existsByInterviewIdAndInterviewerUserId(entity.getInterviewId(), actor)) throw bad("Feedback already exists for this interviewer and interview");
        entity.setFeedback(clean(entity.getFeedback())); entity.setRecommendation(clean(entity.getRecommendation()));
        InterviewFeedback saved=repository.save(entity); auditService.record("CREATE","InterviewFeedback",saved.getId(),"SUCCESS"); return saved;
    }
    public InterviewFeedback update(UUID id, InterviewFeedback patch) {
        if(patch==null) throw bad("Request body is required"); InterviewFeedback existing=get(id);
        if (patch.getInterviewId()!=null && !patch.getInterviewId().equals(existing.getInterviewId())) throw bad("interviewId cannot be changed");
        if (patch.getInterviewerUserId()!=null && !patch.getInterviewerUserId().equals(existing.getInterviewerUserId())) throw bad("interviewerUserId cannot be changed");
        if (patch.getFeedback()!=null) existing.setFeedback(clean(patch.getFeedback())); if (patch.getRecommendation()!=null) existing.setRecommendation(clean(patch.getRecommendation()));
        InterviewFeedback saved=repository.save(existing); auditService.record("UPDATE","InterviewFeedback",id,"SUCCESS"); return saved;
    }
    public void delete(UUID id) { InterviewFeedback existing=get(id);  repository.delete(existing); repository.flush(); auditService.record("DELETE","InterviewFeedback",id,"SUCCESS"); }
    private static void assertCanManage(InterviewFeedback feedback) {
        if (!SecurityUtils.isPrivileged() && !SecurityUtils.currentUserId().equals(feedback.getInterviewerUserId())) {
            throw new org.springframework.security.access.AccessDeniedException("You can access only your own interview feedback");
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
