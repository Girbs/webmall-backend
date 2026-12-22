package com.webmall.identity.repository;

import com.webmall.identity.domain.PermissionSet;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface PermissionSetRepository extends JpaRepository<PermissionSet, Long> {

    Optional<PermissionSet> findByCode(String code);
}
