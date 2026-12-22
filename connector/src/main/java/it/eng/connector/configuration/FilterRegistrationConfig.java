package it.eng.connector.configuration;

import it.eng.connector.filter.ApiTenantContextFilter;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class FilterRegistrationConfig {

    /**
     * Prevents Spring Boot from auto-registering {@link ApiTenantContextFilter} as a global servlet filter.
     * The filter is added only to the admin security filter chain via {@code ConnectorSecurityConfig}.
     *
     * @param filter the filter bean to disable for global registration
     * @return a disabled {@link FilterRegistrationBean}
     */
    @Bean
    FilterRegistrationBean<ApiTenantContextFilter> apiTenantContextFilterRegistration(
            ApiTenantContextFilter filter) {
        FilterRegistrationBean<ApiTenantContextFilter> registration = new FilterRegistrationBean<>(filter);
        registration.setEnabled(false);
        return registration;
    }
}

