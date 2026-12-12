package com.leonardorozza.mvgrreparacionesbackend.controller;

import com.leonardorozza.mvgrreparacionesbackend.config.security.RateLimitProperties;
import com.leonardorozza.mvgrreparacionesbackend.exceptions.GlobalExceptionHandler;
import com.leonardorozza.mvgrreparacionesbackend.service.dto.AuthResponseDto;
import com.leonardorozza.mvgrreparacionesbackend.service.dto.RegisterRequestDto;
import com.leonardorozza.mvgrreparacionesbackend.service.impl.AuthService;
import com.leonardorozza.mvgrreparacionesbackend.service.impl.CuentaService;
import com.leonardorozza.mvgrreparacionesbackend.service.impl.RegistroService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.validation.beanvalidation.LocalValidatorFactoryBean;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** Registration goes straight to RegistroService with the plain request DTO and Bean Validation. */
class AuthControllerRegisterTest {
    private static final String BODY = "{\"nombreTaller\":\"Taller\",\"nombreAdmin\":\"Titular\","
            + "\"email\":\"test@example.com\",\"password\":\" exact password \"}";
    private final RegistroService registro = mock(RegistroService.class);
    private final AuthService auth = mock(AuthService.class);
    private final CuentaService account = mock(CuentaService.class);
    private MockMvc mvc;

    @BeforeEach void setup() {
        var validator = new LocalValidatorFactoryBean();
        validator.afterPropertiesSet();
        mvc = MockMvcBuilders.standaloneSetup(new AuthController(auth, registro, account, new RateLimitProperties()))
                .setValidator(validator).setControllerAdvice(new GlobalExceptionHandler()).build();
    }

    @Test void registersWith201NoStoreJsonAndTheExactPassword() throws Exception {
        var expected = new RegisterRequestDto("Taller", null, "Titular", "test@example.com", " exact password ");
        when(registro.registrar(eq(expected), any())).thenReturn(
                new AuthResponseDto("synthetic-token", "Bearer", "current@example.com", true));

        mvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON).content(BODY)
                        .header(HttpHeaders.ACCEPT, "text/plain"))
                .andExpect(status().isCreated())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(header().doesNotExist(HttpHeaders.ETAG))
                .andExpect(jsonPath("$.token").value("synthetic-token"))
                .andExpect(jsonPath("$.type").value("Bearer"))
                .andExpect(jsonPath("$.email").value("current@example.com"))
                .andExpect(jsonPath("$.emailVerificado").value(true));
        verify(registro).registrar(eq(expected), any());
        verifyNoInteractions(auth, account);
    }

    @Test void invalidRegistrationIsRejectedBeforeReachingTheService() throws Exception {
        mvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON)
                        .content(BODY.replace("test@example.com", "not-an-email")))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(registro);
    }

    @Test void nonJsonBodyIsRejectedWith415() throws Exception {
        mvc.perform(post("/api/auth/register").contentType(MediaType.TEXT_PLAIN).content(BODY))
                .andExpect(status().isUnsupportedMediaType());
        verifyNoInteractions(registro);
    }
}
