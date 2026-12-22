package com.webmall.company.repository;

import com.webmall.company.domain.Company;
import org.springframework.data.jpa.repository.JpaRepository;

public interface CompanyRepository extends JpaRepository<Company, Long> {

    boolean existsByStorefrontSlugAndIdNot(String storefrontSlug, Long id);
}
