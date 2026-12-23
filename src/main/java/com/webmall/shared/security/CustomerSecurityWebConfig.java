package com.webmall.shared.security;

import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/** Applies the customer context to the customer API; registration (POST /customers) stays public. */
@Configuration
public class CustomerSecurityWebConfig implements WebMvcConfigurer {

    /** Every authenticated customer endpoint lives under this prefix. */
    public static final String CUSTOMER_API_PATH = "/webmall/api/v1/customers/me/**";

    private final CustomerContextInterceptor interceptor;

    public CustomerSecurityWebConfig(CustomerContextInterceptor interceptor) {
        this.interceptor = interceptor;
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(interceptor).addPathPatterns(CUSTOMER_API_PATH);
    }
}
