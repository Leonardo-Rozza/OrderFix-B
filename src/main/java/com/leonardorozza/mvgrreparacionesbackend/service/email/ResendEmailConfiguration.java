package com.leonardorozza.mvgrreparacionesbackend.service.email;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Shared HTTPS transport; constructing a disabled or unconfigured application performs no I/O. */
@Configuration(proxyBeanMethods = false)
public class ResendEmailConfiguration {
    @Bean
    public ResendEmailClient resendEmailClient(@Value("${API_KEY_RESEND:}") String apiKey) {
        return new ResendEmailClient(apiKey);
    }
}
