package com.gesmio.platform.recruitment.controller;

import com.gesmio.platform.common.crud.PageResponse;
import com.gesmio.platform.recruitment.service.JobOpeningService;
import com.gesmio.platform.recruitment.entity.JobOpening;
import jakarta.validation.Valid;
import java.util.Map;
import java.util.UUID;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.DeleteMapping;

@RestController
@RequestMapping("/api/v1/recruitment/job-openings")
public class JobOpeningController {
    private final JobOpeningService service;
    public JobOpeningController(JobOpeningService service) { this.service = service; }

    @GetMapping
    public PageResponse<JobOpening> list(@RequestParam Map<String, String> params,
            @PageableDefault(size = 20) Pageable pageable) {
        return service.list(params, pageable);
    }

    @GetMapping("/{id}")
    public JobOpening get(@PathVariable UUID id) { return service.get(id); }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public JobOpening create(@Valid @RequestBody JobOpening body) { return service.create(body); }

    @PutMapping("/{id}")
    public JobOpening update(@PathVariable UUID id, @Valid @RequestBody JobOpening body) { return service.update(id, body); }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable UUID id) { service.delete(id); }
}
