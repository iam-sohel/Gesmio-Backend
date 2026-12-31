
package com.gesmio.platform.projects.controller;

import com.gesmio.platform.common.dto.PageResponse;
import com.gesmio.platform.projects.entity.ProjectMember;
import com.gesmio.platform.projects.service.ProjectMemberService;
import jakarta.validation.Valid;
import java.util.Map;
import java.util.UUID;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/projects/project-members")
public class ProjectMemberController {

    private final ProjectMemberService service;

    public ProjectMemberController(ProjectMemberService service) {
        this.service = service;
    }

    @GetMapping
    public PageResponse<ProjectMember> list(
            @RequestParam Map<String, String> params,
            @PageableDefault(size = 20) Pageable pageable) {

        return service.list(params, pageable);
    }

    @GetMapping("/{id}")
    public ProjectMember get(@PathVariable UUID id) {
        return service.get(id);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public ProjectMember create(
            @Valid @RequestBody ProjectMember body) {

        return service.create(body);
    }

    @PutMapping("/{id}")
    public ProjectMember update(
            @PathVariable UUID id,
            @Valid @RequestBody ProjectMember body) {

        return service.update(id, body);
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable UUID id) {
        service.delete(id);
    }
}
