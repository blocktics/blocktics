package io.blocktics.monitoring.config;

import io.blocktics.monitoring.service.RequestActivityInterceptor;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

@Configuration
public class MonitoringConfig implements WebMvcConfigurer {

    private final RequestActivityInterceptor interceptor;

    public MonitoringConfig(RequestActivityInterceptor interceptor) {
        this.interceptor = interceptor;
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(interceptor).order(interceptor.getOrder());
    }
}
