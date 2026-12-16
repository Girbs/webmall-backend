package com.webmall.merchant.repository;

import com.webmall.merchant.domain.Merchant;
import org.springframework.data.jpa.repository.JpaRepository;

public interface MerchantRepository extends JpaRepository<Merchant, Long> {

    boolean existsByStorefrontSlugAndIdNot(String storefrontSlug, Long id);
}
