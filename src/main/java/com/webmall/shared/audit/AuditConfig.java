package com.webmall.shared.audit;

import com.webmall.shared.security.MerchantContextHolder;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.domain.AuditorAware;
import org.springframework.data.jpa.repository.config.EnableJpaAuditing;

import java.util.Optional;

/** Fills the created_by / updated_by audit columns from the current merchant context (or "system"). */
@Configuration
@EnableJpaAuditing(auditorAwareRef = "auditorProvider")
public class AuditConfig {

    @Bean
    public AuditorAware<String> auditorProvider() {
        return () -> Optional.of(MerchantContextHolder.current()
                .map(context -> context.email())
                .orElse("system"));
    }
}
