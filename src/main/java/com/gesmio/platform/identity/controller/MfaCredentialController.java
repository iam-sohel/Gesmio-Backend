package com.gesmio.platform.identity.controller;

import com.gesmio.platform.common.crud.PageResponse;
import com.gesmio.platform.identity.service.MfaCredentialService;
import com.gesmio.platform.identity.entity.MfaCredential;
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
@RequestMapping("/api/v1/identity/mfa-credentials")
public class MfaCredentialController {
    private final MfaCredentialService service;
    public MfaCredentialController(MfaCredentialService service) { this.service = service; }

    @GetMapping
    public PageResponse<MfaCredential> list(@RequestParam Map<String, String> params,
            @PageableDefault(size = 20) Pageable pageable) {
        return service.list(params, pageable);
    }

    @GetMapping("/{id}")
    public MfaCredential get(@PathVariable UUID id) { return service.get(id); }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public MfaCredential create(@Valid @RequestBody MfaCredential body) { return service.create(body); }

    @PutMapping("/{id}")
    public MfaCredential update(@PathVariable UUID id, @Valid @RequestBody MfaCredential body) { return service.update(id, body); }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable UUID id) { service.delete(id); }
}
