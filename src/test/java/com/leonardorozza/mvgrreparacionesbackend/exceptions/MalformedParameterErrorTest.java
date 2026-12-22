package com.leonardorozza.mvgrreparacionesbackend.exceptions;

import org.apache.tomcat.util.http.InvalidParameterException;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Tomcat rejects a query such as "?=" when the parameters are first read: that is the caller's mistake, not ours. */
class MalformedParameterErrorTest {

    private final MockMvc mvc = MockMvcBuilders.standaloneSetup(new Listing())
            .setControllerAdvice(new GlobalExceptionHandler()).build();

    @Test
    void aParameterWithoutNameIsABadRequest() throws Exception {
        mvc.perform(get("/listing"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("PARAMETRO_INVALIDO"))
                .andExpect(jsonPath("$.message").value("La dirección tiene un parámetro mal escrito."));
    }

    @RestController
    static class Listing {
        @GetMapping("/listing")
        String list() {
            throw new InvalidParameterException("Invalid chunk starting at byte [0]");
        }
    }
}
