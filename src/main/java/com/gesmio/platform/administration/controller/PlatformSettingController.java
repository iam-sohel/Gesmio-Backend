
package com.gesmio.platform.administration.controller;

import com.gesmio.platform.administration.entity.PlatformSetting;
import com.gesmio.platform.administration.service.PlatformSettingService;
import com.gesmio.platform.common.dto.PageResponse;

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
@RequestMapping("/api/v1/administration/platform-settings")
public class PlatformSettingController {

    private final PlatformSettingService service;

    public PlatformSettingController(PlatformSettingService service) {
        this.service = service;
    }

    @GetMapping
    public PageResponse<PlatformSetting> list(
            @RequestParam Map<String, String> params,
            @PageableDefault(size = 20) Pageable pageable) {

        return service.list(params, pageable);
    }

    @GetMapping("/{id}")
    public PlatformSetting get(@PathVariable UUID id) {
        return service.get(id);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public PlatformSetting create(
            @Valid @RequestBody PlatformSetting body) {

        return service.create(body);
    }

    @PutMapping("/{id}")
    public PlatformSetting update(
            @PathVariable UUID id,
            @Valid @RequestBody PlatformSetting body) {

        return service.update(id, body);
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable UUID id) {
        service.delete(id);
    }
}
