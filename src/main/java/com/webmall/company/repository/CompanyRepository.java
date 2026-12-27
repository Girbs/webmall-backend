package com.webmall.company.repository;

import com.webmall.company.domain.Company;
import org.springframework.data.jpa.repository.JpaRepository;

public interface CompanyRepository extends JpaRepository<Company, Long> {

    @org.springframework.data.jpa.repository.Query(value = "select c.id from company c where "
            + com.webmall.company.api.CompanyLookup.ONLINE_SELLER + " and "
            + com.webmall.company.api.CompanyLookup.SELLER_KEY + " = :slug", nativeQuery = true)
    java.util.Optional<Long> storefrontId(@org.springframework.data.repository.query.Param("slug") String slug);

    interface SetupProgress {
        boolean getProfile();
        boolean getLogo();
        boolean getBanner();
        boolean getCatalog();
        boolean getReception();
    }

    @org.springframework.data.jpa.repository.Query(value = """
            select c.profile_reviewed as profile,
                   (c.logo_key is not null or coalesce(trim(c.logo_url),'') <> '') as logo,
                   (c.banner_key is not null) as banner,
                   exists (select 1 from product p where p.company_id = c.id and p.status = 'ACTIVE'
                           and p.unit is not null) as catalog,
                   exists (select 1 from reception r where r.company_id = c.id and r.source_type = 'PURCHASE'
                           and r.status = 'POSTED') as reception
            from company c where c.id = :companyId
            """, nativeQuery = true)
    SetupProgress setupProgress(@org.springframework.data.repository.query.Param("companyId") Long companyId);

    boolean existsByStorefrontSlug(String storefrontSlug);
}
