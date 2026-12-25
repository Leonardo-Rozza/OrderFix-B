package com.leonardorozza.mvgrreparacionesbackend.observability;

import org.springframework.http.server.ServletServerHttpResponse;
import java.util.Map;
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
        String code = code(body, response);
        if (code != null && request instanceof ServletServerHttpRequest servlet)
            servlet.getServletRequest().setAttribute(ATTRIBUTE, code);
        return body;
    }

    /** Photos answer their failures with a map. */
    private static String code(Object body, ServerHttpResponse response) {
        if (body instanceof ApiError error) return error.getCode();
        boolean failed = response instanceof ServletServerHttpResponse servlet && servlet.getServletResponse().getStatus() >= 400;
        return failed && body instanceof Map<?, ?> map && map.get("code") instanceof String code ? code : null;
    }
}
