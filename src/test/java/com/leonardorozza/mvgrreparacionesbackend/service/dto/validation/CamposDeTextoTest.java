package com.leonardorozza.mvgrreparacionesbackend.service.dto.validation;

import jakarta.validation.constraints.Size;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.ClassPathScanningCandidateComponentProvider;
import org.springframework.core.type.filter.AnnotationTypeFilter;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Type;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/** Every text that a request body brings says what it accepts. A new field without a rule fails here. */
class CamposDeTextoTest {

    private static final String RAIZ = "com.leonardorozza.mvgrreparacionesbackend";

    /** Not written by a person as text: secrets that must arrive untouched, and values another check reads whole. */
    private static final Set<String> SIN_REGLA = Set.of(
            "AceptarInvitacionRequestDto.token", "AceptarInvitacionRequestDto.nuevaPassword",
            "CambiarPasswordRequestDto.passwordActual", "CambiarPasswordRequestDto.nuevaPassword",
            "CrearUsuarioRequestDTO.password", "LoginRequestDto.password", "RegisterRequestDto.password",
            "ResetPasswordRequestDto.token", "ResetPasswordRequestDto.nuevaPassword",
            "VerificarEmailRequestDto.token", "GoogleLoginRequest.accessToken",
            "FotoRequest.url", "Create.nombre", "Create.mimeType", "Create.sha256", "Request.sitioWeb");

    @Test
    void everyTextOfARequestHasARuleAndALimit() throws Exception {
        List<String> faltan = new ArrayList<>();
        Set<Class<?>> vistas = new HashSet<>();
        for (Class<?> cuerpo : cuerpos()) revisar(cuerpo, vistas, faltan);

        assertThat(vistas).hasSizeGreaterThan(35);
        assertThat(faltan).isEmpty();
    }

    private static Set<Class<?>> cuerpos() throws ClassNotFoundException {
        var scanner = new ClassPathScanningCandidateComponentProvider(false);
        scanner.addIncludeFilter(new AnnotationTypeFilter(RestController.class));
        Set<Class<?>> cuerpos = new HashSet<>();
        for (var bean : scanner.findCandidateComponents(RAIZ)) {
            for (Method metodo : Class.forName(bean.getBeanClassName()).getDeclaredMethods()) {
                for (var parametro : metodo.getParameters()) {
                    if (parametro.isAnnotationPresent(RequestBody.class)) cuerpos.add(parametro.getType());
                }
            }
        }
        return cuerpos;
    }

    private static void revisar(Class<?> tipo, Set<Class<?>> vistas, List<String> faltan) {
        if (!tipo.getName().startsWith(RAIZ) || tipo.isEnum() || !vistas.add(tipo)) return;
        for (Field campo : tipo.getDeclaredFields()) {
            if (Modifier.isStatic(campo.getModifiers())) continue;
            String nombre = tipo.getSimpleName() + "." + campo.getName();
            if (campo.getType() == String.class && !SIN_REGLA.contains(nombre)) {
                if (!campo.isAnnotationPresent(Texto.class) && !campo.isAnnotationPresent(SinEmojis.class)) faltan.add(nombre + ": regla");
                if (!campo.isAnnotationPresent(Size.class)) faltan.add(nombre + ": largo");
            }
            for (Class<?> dentro : clases(campo.getGenericType())) revisar(dentro, vistas, faltan);
        }
    }

    private static List<Class<?>> clases(Type tipo) {
        if (tipo instanceof Class<?> clase) return List.of(clase);
        List<Class<?>> clases = new ArrayList<>();
        if (tipo instanceof ParameterizedType generico) {
            for (Type argumento : generico.getActualTypeArguments()) clases.addAll(clases(argumento));
        }
        return clases;
    }
}
