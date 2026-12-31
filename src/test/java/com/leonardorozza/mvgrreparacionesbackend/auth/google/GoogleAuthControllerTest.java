package com.leonardorozza.mvgrreparacionesbackend.auth.google;

import com.leonardorozza.mvgrreparacionesbackend.config.security.RateLimitProperties;
import com.leonardorozza.mvgrreparacionesbackend.exceptions.GlobalExceptionHandler;
import com.leonardorozza.mvgrreparacionesbackend.exceptions.ResourceNotFoundException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.validation.beanvalidation.LocalValidatorFactoryBean;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class GoogleAuthControllerTest {
    private final GoogleLoginService service = mock(GoogleLoginService.class);
    private MockMvc mvc;

    @BeforeEach void setup() {
        var validator = new LocalValidatorFactoryBean();
        validator.afterPropertiesSet();
        mvc = MockMvcBuilders.standaloneSetup(new GoogleAuthController(service, new RateLimitProperties()))
                .setValidator(validator).setControllerAdvice(new GlobalExceptionHandler()).build();
    }

    @Test void aSessionAnswersWithTheContractFieldsOnly() throws Exception {
        when(service.login(any(), any(), any())).thenReturn(
                new GoogleLoginResponse("SESION", "jwt", "Bearer", "a@x.test", true, null));
        mvc.perform(post("/api/auth/google").contentType(MediaType.APPLICATION_JSON).content("{\"accessToken\":\"abc\"}"))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.estado").value("SESION"))
                .andExpect(jsonPath("$.token").value("jwt"))
                .andExpect(jsonPath("$.type").value("Bearer"))
                .andExpect(jsonPath("$.email").value("a@x.test"))
                .andExpect(jsonPath("$.emailVerificado").value(true))
                .andExpect(jsonPath("$.nombreSugerido").doesNotExist());
    }

    @Test void aPendingRegistrationAnswersWithoutTokenFields() throws Exception {
        when(service.login(any(), any(), any())).thenReturn(GoogleLoginResponse.registroPendiente("a@x.test", "Ana"));
        mvc.perform(post("/api/auth/google").contentType(MediaType.APPLICATION_JSON).content("{\"accessToken\":\"abc\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.estado").value("REGISTRO_PENDIENTE"))
                .andExpect(jsonPath("$.email").value("a@x.test"))
                .andExpect(jsonPath("$.nombreSugerido").value("Ana"))
                .andExpect(jsonPath("$.token").doesNotExist())
                .andExpect(jsonPath("$.emailVerificado").doesNotExist());
    }

    @Test void theOnboardingFieldsReachTheService() throws Exception {
        when(service.login(any(), any(), any())).thenReturn(GoogleLoginResponse.registroPendiente("a@x.test", "Ana"));
        mvc.perform(post("/api/auth/google").contentType(MediaType.APPLICATION_JSON).content(
                "{\"accessToken\":\"abc\",\"nombreTaller\":\"Taller\",\"nombreAdmin\":\"Ana\",\"telefonoTaller\":\"1155550000\",\"documentosAceptados\":[1,2]}"))
                .andExpect(status().isOk());
        verify(service).login(eq(new GoogleLoginRequest("abc", "Taller", "Ana", "1155550000", java.util.List.of(1L, 2L))), any(), any());
    }

    @Test void aMissingCredentialIsRejectedBeforeTheService() throws Exception {
        mvc.perform(post("/api/auth/google").contentType(MediaType.APPLICATION_JSON).content("{\"accessToken\":\" \"}"))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(service);
    }

    @Test void disabledAnswersNotFound() throws Exception {
        when(service.login(any(), any(), any())).thenThrow(new ResourceNotFoundException("Recurso no encontrado"));
        mvc.perform(post("/api/auth/google").contentType(MediaType.APPLICATION_JSON).content("{\"accessToken\":\"abc\"}"))
                .andExpect(status().isNotFound());
    }

    @Test void anInvalidCredentialAnswers401WithItsCode() throws Exception {
        when(service.login(any(), any(), any())).thenThrow(new GoogleCredentialInvalidException());
        mvc.perform(post("/api/auth/google").contentType(MediaType.APPLICATION_JSON).content("{\"accessToken\":\"abc\"}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("GOOGLE_CREDENCIAL_INVALIDA"));
    }

    @Test void anUnavailableGoogleAnswers503WithItsCode() throws Exception {
        when(service.login(any(), any(), any())).thenThrow(new GoogleUnavailableException());
        mvc.perform(post("/api/auth/google").contentType(MediaType.APPLICATION_JSON).content("{\"accessToken\":\"abc\"}"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value("GOOGLE_NO_RESPONDE"))
                .andExpect(jsonPath("$.message").value("Google no respondió. Probá de nuevo en un momento."));
    }
}
