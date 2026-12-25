package com.leonardorozza.mvgrreparacionesbackend.observability;

import com.leonardorozza.mvgrreparacionesbackend.exceptions.ApiError;
import org.springframework.core.MethodParameter;
import org.springframework.http.MediaType;
import org.springframework.http.converter.HttpMessageConverter;
import org.springframework.http.server.ServerHttpRequest;
import org.springframework.http.server.ServerHttpResponse;
import org.springframework.http.server.ServletServerHttpRequest;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.servlet.mvc.method.annotation.ResponseBodyAdvice;

/** Leaves the code of a refused operation (such as STOCK_INSUFICIENTE) for the line of its request. */
@RestControllerAdvice
public class ApiErrorCodeAdvice implements ResponseBodyAdvice<Object> {

    static final String ATTRIBUTE = ApiErrorCodeAdvice.class.getName();

    @Override
    public boolean supports(MethodParameter returnType, Class<? extends HttpMessageConverter<?>> converterType) {
        return true;
    }

    @Override
    public Object beforeBodyWrite(Object body, MethodParameter returnType, MediaType contentType,
            Class<? extends HttpMessageConverter<?>> converterType, ServerHttpRequest request, ServerHttpResponse response) {
        if (body instanceof ApiError error && error.getCode() != null && request instanceof ServletServerHttpRequest servlet)
            servlet.getServletRequest().setAttribute(ATTRIBUTE, error.getCode());
        return body;
    }
}
