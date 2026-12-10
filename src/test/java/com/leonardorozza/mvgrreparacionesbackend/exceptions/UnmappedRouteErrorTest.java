package com.leonardorozza.mvgrreparacionesbackend.exceptions;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.Configuration;
import org.springframework.mock.web.MockServletContext;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.context.support.AnnotationConfigWebApplicationContext;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;
import org.springframework.web.servlet.config.annotation.ResourceHandlerRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Unmapped routes must answer 404 with the ApiError shape, not 500. */
class UnmappedRouteErrorTest {

    private AnnotationConfigWebApplicationContext context;
    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        context = new AnnotationConfigWebApplicationContext();
        context.setServletContext(new MockServletContext());
        context.register(Fixture.class);
        context.refresh();
        mvc = MockMvcBuilders.webAppContextSetup(context).build();
    }

    @AfterEach
    void tearDown() {
        context.close();
    }

    @Test
    void unmappedRouteAnswersNotFoundWithApiErrorShape() throws Exception {
        mvc.perform(get("/api/aceptaciones-legales"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value(404))
                .andExpect(jsonPath("$.path").value("/api/aceptaciones-legales"))
                .andExpect(jsonPath("$.error").exists())
                .andExpect(jsonPath("$.message").exists());
    }

    @Test
    void wrongMethodOnMappedRouteIsNotReportedAsNotFound() throws Exception {
        mvc.perform(post("/api/probe"))
                .andExpect(status().isMethodNotAllowed());
    }

    @Test
    void domainNotFoundStillWins() throws Exception {
        mvc.perform(get("/api/missing-resource"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("domain-missing"));
    }

    @Configuration
    @EnableWebMvc
    static class Fixture implements WebMvcConfigurer {
        @org.springframework.context.annotation.Bean
        Probe probe() { return new Probe(); }

        @org.springframework.context.annotation.Bean
        GlobalExceptionHandler advice() { return new GlobalExceptionHandler(); }

        /** Mirrors Spring Boot's catch-all static handler, source of NoResourceFoundException. */
        @Override
        public void addResourceHandlers(ResourceHandlerRegistry registry) {
            registry.addResourceHandler("/**").addResourceLocations("classpath:/static/");
        }
    }

    @RestController
    static class Probe {
        @GetMapping("/api/probe")
        String ok() { return "ok"; }

        @GetMapping("/api/missing-resource")
        String missing() { throw new ResourceNotFoundException("domain-missing"); }
    }
}
