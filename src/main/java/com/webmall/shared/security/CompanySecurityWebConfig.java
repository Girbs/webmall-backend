package com.webmall.shared.security;

import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/** Applies the company context to the company-scoped API only; legacy company/inventory endpoints are untouched. */
@Configuration
public class CompanySecurityWebConfig implements WebMvcConfigurer {

    /** Every authenticated company-scoped endpoint lives under this prefix (registration is public onboarding). */
    public static final String COMPANY_API_PATH = "/webmall/api/v1/merchants/me/**";


    private final CompanyContextInterceptor interceptor;

    public CompanySecurityWebConfig(CompanyContextInterceptor interceptor) {
        this.interceptor = interceptor;
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(interceptor).addPathPatterns(COMPANY_API_PATH);
    }
}
