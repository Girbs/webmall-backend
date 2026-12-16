package com.webmall.shared.security;

import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/** Applies the merchant context to the merchant-scoped API only; legacy company/inventory endpoints are untouched. */
@Configuration
public class MerchantSecurityWebConfig implements WebMvcConfigurer {

    /** Every authenticated merchant-scoped endpoint lives under this prefix (registration is public onboarding). */
    public static final String MERCHANT_API_PATH = "/webmall/api/v1/merchants/me/**";


    private final MerchantContextInterceptor interceptor;

    public MerchantSecurityWebConfig(MerchantContextInterceptor interceptor) {
        this.interceptor = interceptor;
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(interceptor).addPathPatterns(MERCHANT_API_PATH);
    }
}
