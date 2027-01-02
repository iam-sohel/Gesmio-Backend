package com.gesmio.platform.employees.controller;

import com.gesmio.platform.employees.entity.Employee;
import com.gesmio.platform.employees.service.CurrentEmployeeService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Self-service profile. Replaces the need to read the organization-wide directory for one's own record. */
@RestController
@RequestMapping("/api/v1/me")
public class MeEmployeeController {

    private final CurrentEmployeeService currentEmployee;

    public MeEmployeeController(CurrentEmployeeService currentEmployee) {
        this.currentEmployee = currentEmployee;
    }

    @GetMapping("/employee-profile")
    public Employee profile() {
        return currentEmployee.require();
    }
}
