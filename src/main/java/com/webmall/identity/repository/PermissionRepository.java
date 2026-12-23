package com.webmall.identity.repository;

import com.webmall.identity.domain.PermissionDefinition;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface PermissionRepository extends JpaRepository<PermissionDefinition, Long> {

    List<PermissionDefinition> findByDeveloperNameIn(java.util.Collection<String> developerNames);

    List<PermissionDefinition> findAllByOrderByModuleAscLabelAsc();
}
