package com.leonardorozza.mvgrreparacionesbackend.config;

import com.leonardorozza.mvgrreparacionesbackend.config.filter.JwtFilter;
import com.leonardorozza.mvgrreparacionesbackend.cuenta.export.http.ExportHttpGuardFilter;
import com.leonardorozza.mvgrreparacionesbackend.cuenta.closure.http.WorkshopClosureHttpGuardFilter;
import com.leonardorozza.mvgrreparacionesbackend.config.filter.PublicEndpointRateLimitFilter;
import com.leonardorozza.mvgrreparacionesbackend.config.security.LegalPublicDocumentRequestMatcher;
import com.leonardorozza.mvgrreparacionesbackend.config.security.LegalPublicRequirementsRequestMatcher;
import com.leonardorozza.mvgrreparacionesbackend.config.security.LegalPrivateRequirementsAuthenticationEntryPoint;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.AuthenticationProvider;
import org.springframework.security.authentication.dao.DaoAuthenticationProvider;
import org.springframework.security.config.annotation.authentication.configuration.AuthenticationConfiguration;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.annotation.web.configurers.HeadersConfigurer;
import org.springframework.security.web.header.writers.ReferrerPolicyHeaderWriter;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.authentication.DelegatingAuthenticationEntryPoint;
import org.springframework.security.web.authentication.HttpStatusEntryPoint;
import org.springframework.security.web.authentication.Http403ForbiddenEntryPoint;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.web.cors.CorsConfigurationSource;

import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;

import static org.springframework.security.config.Customizer.withDefaults;

@Configuration
@EnableWebSecurity
@EnableMethodSecurity
@RequiredArgsConstructor
public class SecurityConfig {

    private final JwtFilter jwtFilter;
    private final PublicEndpointRateLimitFilter publicEndpointRateLimitFilter;
    private final UserDetailsService userDetailsService;
    private final LegalPublicDocumentRequestMatcher legalPublicDocumentRequestMatcher;
    private final LegalPublicRequirementsRequestMatcher legalPublicRequirementsRequestMatcher;

    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http,
            ObjectProvider<LegalPrivateRequirementsAuthenticationEntryPoint> privateLegalEntryPoint,
            ObjectProvider<ExportHttpGuardFilter> exportGuard,
            ObjectProvider<WorkshopClosureHttpGuardFilter> closureGuard) throws Exception {
        http
                .csrf(AbstractHttpConfigurer::disable)
                .exceptionHandling(exceptions -> {
                    // Consent endpoints answer 401 when unauthenticated; everything else keeps the
                    // framework default (403) or the legacy legal entry point when present.
                    AuthenticationEntryPoint legal = privateLegalEntryPoint.getIfAvailable();
                    var entryPoint = new DelegatingAuthenticationEntryPoint(new LinkedHashMap<>(Map.of(
                            PathPatternRequestMatcher.withDefaults().matcher("/api/legales/**"),
                            new HttpStatusEntryPoint(HttpStatus.UNAUTHORIZED))));
                    entryPoint.setDefaultEntryPoint(legal != null ? legal : new Http403ForbiddenEntryPoint());
                    exceptions.authenticationEntryPoint(entryPoint);
                })
                .cors(withDefaults())
                .headers(headers -> headers
                        // HSTS is only written for requests Spring considers secure (see server.forward-headers-strategy).
                        .httpStrictTransportSecurity(hsts -> hsts
                                .includeSubDomains(true)
                                .maxAgeInSeconds(Duration.ofDays(365).toSeconds()))
                        .frameOptions(HeadersConfigurer.FrameOptionsConfig::deny)
                        .contentTypeOptions(withDefaults())
                        .referrerPolicy(referrer -> referrer
                                .policy(ReferrerPolicyHeaderWriter.ReferrerPolicy.STRICT_ORIGIN_WHEN_CROSS_ORIGIN)))
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers(legalPublicDocumentRequestMatcher).permitAll()
                        .requestMatchers(legalPublicRequirementsRequestMatcher).permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/legales/documentos", "/api/legales/documentos/{id}").permitAll()
                        .requestMatchers("/api/auth/**").permitAll()
                        .requestMatchers("/api/pagos/webhook").permitAll()
                        .requestMatchers("/api/seguimiento/**").permitAll()
                        .requestMatchers("/actuator/health", "/actuator/health/**").permitAll()
                        //.requestMatchers("/swagger-ui/**", "/v3/api-docs/**", "/swagger-ui.html").permitAll()
                        .anyRequest().authenticated()
                )
                .authenticationProvider(authenticationProvider())
                .addFilterBefore(jwtFilter, UsernamePasswordAuthenticationFilter.class)
                .addFilterBefore(publicEndpointRateLimitFilter, JwtFilter.class);
        exportGuard.ifAvailable(filter -> http.addFilterAfter(filter, JwtFilter.class));
        closureGuard.ifAvailable(filter -> http.addFilterAfter(filter, JwtFilter.class));
        return http.build();
    }

    @Bean
    public AuthenticationProvider authenticationProvider() {
        DaoAuthenticationProvider provider = new DaoAuthenticationProvider(userDetailsService);
        provider.setPasswordEncoder(passwordEncoder());
        return provider;
    }

    @Bean
    public AuthenticationManager authenticationManager(AuthenticationConfiguration authConfig) throws Exception {
        return authConfig.getAuthenticationManager();
    }

    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }
}
