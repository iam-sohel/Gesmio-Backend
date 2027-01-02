package com.gesmio.platform.employees.controller;

import com.gesmio.platform.common.dto.PageResponse;
import com.gesmio.platform.employees.service.ManagerTeamService;
import com.gesmio.platform.employees.service.ManagerTeamService.TeamMemberView;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Manager workspace: the authenticated manager's own team. Path is covered by PERM_MANAGER_ACCESS. */
@RestController
@RequestMapping("/api/v1/manager")
public class ManagerTeamController {

    private final ManagerTeamService service;

    public ManagerTeamController(ManagerTeamService service) {
        this.service = service;
    }

    @GetMapping("/team")
    public PageResponse<TeamMemberView> team(
            @PageableDefault(size = 20, sort = "employeeCode") Pageable pageable) {
        return service.team(pageable);
    }
}
