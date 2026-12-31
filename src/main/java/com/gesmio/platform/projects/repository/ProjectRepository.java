package com.gesmio.platform.projects.repository;
import com.gesmio.platform.projects.entity.Project;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
public interface ProjectRepository extends JpaRepository<Project, UUID>, JpaSpecificationExecutor<Project> {
    boolean existsByCode(String code);
    boolean existsByCodeAndIdNot(String code, UUID id);
}
