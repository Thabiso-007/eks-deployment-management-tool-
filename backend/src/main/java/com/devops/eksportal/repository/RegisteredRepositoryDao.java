package com.devops.eksportal.repository;

import com.devops.eksportal.model.RegisteredRepository;
import com.devops.eksportal.model.ServiceArchitectureType;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface RegisteredRepositoryDao extends JpaRepository<RegisteredRepository, String> {
    Optional<RegisteredRepository> findByServiceName(String serviceName);
    List<RegisteredRepository> findByArchitectureType(ServiceArchitectureType architectureType);
}
