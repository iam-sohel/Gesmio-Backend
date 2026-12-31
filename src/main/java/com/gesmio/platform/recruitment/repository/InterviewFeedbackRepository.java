package com.gesmio.platform.recruitment.repository;

import com.gesmio.platform.recruitment.entity.InterviewFeedback;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

public interface InterviewFeedbackRepository extends JpaRepository<InterviewFeedback, UUID>, JpaSpecificationExecutor<InterviewFeedback> {
    boolean existsByInterviewIdAndInterviewerUserId(UUID interviewId, UUID interviewerUserId);
        boolean existsByInterviewId(UUID interviewId);
}
