package com.gesmio.platform.tasks.controller;

import com.gesmio.platform.common.exception.BadRequestException;
import com.gesmio.platform.employees.entity.Employee;
import com.gesmio.platform.employees.service.CurrentEmployeeService;
import com.gesmio.platform.projects.entity.Project;
import com.gesmio.platform.projects.repository.ProjectMemberRepository;
import com.gesmio.platform.projects.repository.ProjectRepository;
import com.gesmio.platform.tasks.entity.Task;
import com.gesmio.platform.tasks.entity.TaskAssignment;
import com.gesmio.platform.tasks.repository.TaskAssignmentRepository;
import com.gesmio.platform.tasks.repository.TaskRepository;
import com.gesmio.platform.tasks.service.TaskService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/me")
@Transactional
public class MeTaskController {

    private static final Set<String> STATUSES =
            Set.of("TODO", "IN_PROGRESS", "BLOCKED", "IN_REVIEW", "DONE");

    public record StatusRequest(
            @NotBlank(message = "Task status is required")
            @Pattern(
                    regexp = "(?i)^(TODO|IN_PROGRESS|BLOCKED|IN_REVIEW|DONE)$",
                    message = "Status must be TODO, IN_PROGRESS, BLOCKED, IN_REVIEW or DONE")
            String status) {
    }

    private final CurrentEmployeeService currentEmployee;
    private final TaskAssignmentRepository assignments;
    private final TaskRepository tasks;
    private final ProjectMemberRepository members;
    private final ProjectRepository projects;
    private final TaskService taskService;

    public MeTaskController(
            CurrentEmployeeService currentEmployee,
            TaskAssignmentRepository assignments,
            TaskRepository tasks,
            ProjectMemberRepository members,
            ProjectRepository projects,
            TaskService taskService) {
        this.currentEmployee = currentEmployee;
        this.assignments = assignments;
        this.tasks = tasks;
        this.members = members;
        this.projects = projects;
        this.taskService = taskService;
    }

    @GetMapping("/tasks")
    @Transactional(readOnly = true)
    public List<Task> myTasks() {
        Employee employee = currentEmployee.require();
        List<UUID> taskIds = assignments
                .findByEmployeeIdAndRevokedAtIsNull(employee.getId())
                .stream()
                .map(TaskAssignment::getTaskId)
                .distinct()
                .toList();
        return tasks.findAllById(taskIds);
    }

    @GetMapping("/projects")
    @Transactional(readOnly = true)
    public List<Project> myProjects() {
        Employee employee = currentEmployee.require();
        List<UUID> projectIds = members
                .findByEmployeeIdAndLeftAtIsNull(employee.getId())
                .stream()
                .map(member -> member.getProjectId())
                .distinct()
                .toList();
        return projects.findAllById(projectIds);
    }

    @PostMapping("/tasks/{id}/status")
    public Task updateStatus(
            @PathVariable UUID id,
            @Valid @RequestBody StatusRequest body) {
        if (body == null || body.status() == null || body.status().isBlank()) {
            throw new BadRequestException("Task status is required");
        }
        String status = body.status().trim().toUpperCase(Locale.ROOT);
        if (!STATUSES.contains(status)) {
            throw new BadRequestException("Invalid task status");
        }
        Employee employee = currentEmployee.require();
        return taskService.updateAssignedTaskStatus(id, employee.getId(), status);
    }
}
