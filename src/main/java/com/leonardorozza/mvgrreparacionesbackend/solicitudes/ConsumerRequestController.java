package com.leonardorozza.mvgrreparacionesbackend.solicitudes;

import com.leonardorozza.mvgrreparacionesbackend.service.dto.validation.Texto;
import com.leonardorozza.mvgrreparacionesbackend.shared.EmailNormalizer;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;

@RestController
@RequestMapping(ConsumerRequestController.PATH)
@RequiredArgsConstructor
@Tag(name = "Solicitudes", description = "Pedidos públicos de baja y arrepentimiento (sin login)")
public class ConsumerRequestController {
    public static final String PATH = "/api/solicitudes";

    private final ConsumerRequestService service;

    /** @param sitioWeb hidden field: a person leaves it empty */
    public record Request(
            @NotNull(message = "Elegí qué querés pedir.") ConsumerRequestType tipo,
            @NotBlank(message = "Ingresá tu email.") @Email(message = "Ingresá un email válido.")
            @Size(max = 254, message = "El email es demasiado largo.") @Texto String email,
            @Size(max = 1000, message = "Escribí hasta 1000 caracteres.") @Texto(renglones = true) String motivo,
            @Size(max = 0, message = "No pudimos registrar el pedido. Recargá la página y probá de nuevo.") String sitioWeb) {
        public Request {
            email = EmailNormalizer.normalize(email);
        }

        @Override public String toString() { return "ConsumerRequest[" + tipo + "]"; }
    }

    public record Receipt(String codigo, Instant recibidaEn) { }

    /** The answer never tells whether there is an account with that email. */
    @Operation(summary = "Pedir la baja del plan, el cierre de la cuenta o el arrepentimiento (público)")
    @PostMapping
    public ResponseEntity<Receipt> create(@Valid @RequestBody Request request) {
        return ResponseEntity.status(HttpStatus.CREATED).cacheControl(CacheControl.noStore())
                .body(service.register(request.tipo(), request.email(), request.motivo()));
    }
}
