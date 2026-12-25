package com.leonardorozza.mvgrreparacionesbackend.exceptions;

import com.leonardorozza.mvgrreparacionesbackend.observability.FailureCause;
import com.leonardorozza.mvgrreparacionesbackend.observability.RequestRoute;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.ConstraintViolationException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.MissingRequestValueException;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.multipart.MultipartException;
import org.springframework.web.multipart.support.MissingServletRequestPartException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.servlet.NoHandlerFoundException;
import org.springframework.web.servlet.resource.NoResourceFoundException;
import org.springframework.web.util.DisconnectedClientHelper;
import tools.jackson.databind.exc.MismatchedInputException;

import java.time.LocalDateTime;
import java.util.Map;
import java.util.stream.Collectors;

@RestControllerAdvice
public class GlobalExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    // ================================
    // 404 - Recurso no encontrado
    // ================================
    @ExceptionHandler(ResourceNotFoundException.class)
    public ResponseEntity<ApiError> handleNotFound(ResourceNotFoundException ex,
                                                   HttpServletRequest request) {

        ApiError error = new ApiError(
                LocalDateTime.now(),
                HttpStatus.NOT_FOUND.value(),
                "Recurso no encontrado",
                ex.getMessage(),
                request.getRequestURI(),
                ex.getCode(),
                null
        );

        return ResponseEntity.status(HttpStatus.NOT_FOUND).body(error);
    }

    // ================================
    // 413 - Archivo por encima del límite permitido
    // ================================
    @ExceptionHandler(ArchivoDemasiadoGrandeException.class)
    public ResponseEntity<ApiError> handleArchivoDemasiadoGrande(
            ArchivoDemasiadoGrandeException ex,
            HttpServletRequest request) {
        return archivoDemasiadoGrande(ex.getMessage(), request);
    }

    /** También cubre el rechazo temprano del multipart resolver. */
    @ExceptionHandler(MaxUploadSizeExceededException.class)
    public ResponseEntity<ApiError> handleMaxUploadSize(
            MaxUploadSizeExceededException ex,
            HttpServletRequest request) {
        return archivoDemasiadoGrande(
                "El archivo supera el máximo permitido de 1 MiB.", request);
    }

    @ExceptionHandler({MissingServletRequestPartException.class, MultipartException.class})
    public ResponseEntity<ApiError> handleMultipartInvalido(
            Exception ex, HttpServletRequest request) {
        ApiError error = new ApiError(
                LocalDateTime.now(),
                HttpStatus.BAD_REQUEST.value(),
                "Solicitud inválida",
                "La parte multipart 'file' es obligatoria y debe contener una imagen válida.",
                request.getRequestURI(),
                "QR_COBRO_INVALIDO",
                Map.of("parteRequerida", "file")
        );
        return ResponseEntity.badRequest().body(error);
    }

    @ExceptionHandler(HttpMediaTypeNotSupportedException.class)
    public ResponseEntity<ApiError> handleMediaTypeNotSupported(
            HttpMediaTypeNotSupportedException ex, HttpServletRequest request) {
        ApiError error = new ApiError(
                LocalDateTime.now(),
                HttpStatus.UNSUPPORTED_MEDIA_TYPE.value(),
                "Tipo de contenido no soportado",
                "El tipo de contenido de la solicitud no está soportado.",
                request.getRequestURI()
        );
        return ResponseEntity.status(HttpStatus.UNSUPPORTED_MEDIA_TYPE).body(error);
    }

    // ================================
    // 400 - Bad Request
    // ================================
    @ExceptionHandler(BadRequestException.class)
    public ResponseEntity<ApiError> handleBadRequest(BadRequestException ex,
                                                     HttpServletRequest request) {

        ApiError error = new ApiError(
                LocalDateTime.now(),
                HttpStatus.BAD_REQUEST.value(),
                "Solicitud inválida",
                ex.getMessage(),
                request.getRequestURI(),
                ex.getCode(),
                optionalDetails(ex.getDetails())
        );

        return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(error);
    }

    // ================================
    // 503 - Google no respondió (no dice nada sobre la credencial)
    // ================================
    @ExceptionHandler(com.leonardorozza.mvgrreparacionesbackend.auth.google.GoogleUnavailableException.class)
    public ResponseEntity<ApiError> handleGoogleUnavailable(
            com.leonardorozza.mvgrreparacionesbackend.auth.google.GoogleUnavailableException ex,
            HttpServletRequest request) {
        ApiError error = new ApiError(
                LocalDateTime.now(),
                HttpStatus.SERVICE_UNAVAILABLE.value(),
                "Servicio no disponible",
                ex.getMessage(),
                request.getRequestURI(),
                ex.getCode(),
                null
        );
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).body(error);
    }

    // ================================
    // 401 - Unauthorized
    // ================================
    @ExceptionHandler(UnauthorizedException.class)
    public ResponseEntity<ApiError> handleUnauthorized(UnauthorizedException ex,
                                                       HttpServletRequest request) {

        ApiError error = new ApiError(
                LocalDateTime.now(),
                HttpStatus.UNAUTHORIZED.value(),
                "No autorizado",
                ex.getMessage(),
                request.getRequestURI(),
                ex.getCode(),
                null
        );

        return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(error);
    }

    // ================================
    // VALIDACIÓN @Valid (MethodArgumentNotValidException)
    // ================================
    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ApiError> handleValidationErrors(MethodArgumentNotValidException ex,
                                                           HttpServletRequest request) {

        String message = ex.getBindingResult().getFieldErrors()
                .stream()
                .map(err -> err.getField() + ": " + err.getDefaultMessage())
                .collect(Collectors.joining(" | "));
        // Un mensaje por campo (el primero), para que el frontend marque cada input.
        Map<String, Object> campos = new java.util.LinkedHashMap<>();
        ex.getBindingResult().getFieldErrors()
                .forEach(err -> campos.putIfAbsent(err.getField(), err.getDefaultMessage()));

        // A password BCrypt cannot hash gets its own stable code and a message the user can act on.
        var passwordLarga = ex.getBindingResult().getFieldErrors().stream()
                .filter(err -> "PasswordBytes".equals(err.getCode()))
                .findFirst();

        ApiError error = new ApiError(
                LocalDateTime.now(),
                HttpStatus.BAD_REQUEST.value(),
                "Error de validación",
                passwordLarga.isPresent() ? passwordLarga.get().getDefaultMessage() : message,
                request.getRequestURI(),
                passwordLarga.isPresent() ? "PASSWORD_DEMASIADO_LARGA" : "VALIDACION_FALLIDA",
                campos.isEmpty() ? null : Map.of("campos", campos)
        );

        return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(error);
    }

    // ================================
    // VALIDACIÓN en Path params (@Validated)
    // ================================
    @ExceptionHandler(ConstraintViolationException.class)
    public ResponseEntity<ApiError> handleConstraintViolation(ConstraintViolationException ex,
                                                              HttpServletRequest request) {

        ApiError error = new ApiError(
                LocalDateTime.now(),
                HttpStatus.BAD_REQUEST.value(),
                "Error de validación",
                ex.getMessage(),
                request.getRequestURI()
        );

        return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(error);
    }

    // ================================
    // 402 - Límite del plan alcanzado / suscripción no vigente (invita a upgrade)
    // ================================
    @ExceptionHandler(PlanLimitException.class)
    public ResponseEntity<ApiError> handlePlanLimit(PlanLimitException ex,
                                                    HttpServletRequest request) {

        ApiError error = new ApiError(
                LocalDateTime.now(),
                HttpStatus.PAYMENT_REQUIRED.value(),
                "Límite del plan alcanzado",
                ex.getMessage(),
                request.getRequestURI(),
                ex.getCode(),
                null
        );

        return ResponseEntity.status(HttpStatus.PAYMENT_REQUIRED).body(error);
    }

    // ================================
    // 401 - Credenciales inválidas / fallo de autenticación
    // ================================
    @ExceptionHandler(AuthenticationException.class)
    public ResponseEntity<ApiError> handleAuthentication(AuthenticationException ex,
                                                         HttpServletRequest request) {

        ApiError error = new ApiError(
                LocalDateTime.now(),
                HttpStatus.UNAUTHORIZED.value(),
                "No autorizado",
                "Usuario o contraseña incorrectos",
                request.getRequestURI()
        );

        return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(error);
    }

    // ================================
    // 429 - Backoff por cuenta en login (respuesta genérica, no revela si la cuenta existe)
    // ================================
    @ExceptionHandler(TooManyLoginAttemptsException.class)
    public ResponseEntity<ApiError> handleTooManyLoginAttempts(TooManyLoginAttemptsException ex,
                                                               HttpServletRequest request) {
        ApiError error = new ApiError(
                LocalDateTime.now(),
                HttpStatus.TOO_MANY_REQUESTS.value(),
                "Demasiadas solicitudes",
                "Se alcanzó el límite temporal de solicitudes. Reintentá más tarde.",
                request.getRequestURI()
        );
        return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS)
                .header("Retry-After", String.valueOf(ex.getRetryAfterSeconds()))
                .body(error);
    }

    // ================================
    // 403 - Regla de negocio que niega la acción (con código y mensaje propios)
    // ================================
    @ExceptionHandler(ForbiddenException.class)
    public ResponseEntity<ApiError> handleForbidden(ForbiddenException ex, HttpServletRequest request) {
        ApiError error = new ApiError(
                LocalDateTime.now(),
                HttpStatus.FORBIDDEN.value(),
                "Acceso denegado",
                ex.getMessage(),
                request.getRequestURI(),
                ex.getCode(),
                null
        );
        return ResponseEntity.status(HttpStatus.FORBIDDEN).body(error);
    }

    // ================================
    // 403 - Sin permisos para el recurso
    // ================================
    @ExceptionHandler(AccessDeniedException.class)
    public ResponseEntity<ApiError> handleAccessDenied(AccessDeniedException ex,
                                                       HttpServletRequest request) {

        ApiError error = new ApiError(
                LocalDateTime.now(),
                HttpStatus.FORBIDDEN.value(),
                "Acceso denegado",
                "No tenés permisos para realizar esta acción",
                request.getRequestURI(),
                "ACCESO_DENEGADO",
                null
        );

        return ResponseEntity.status(HttpStatus.FORBIDDEN).body(error);
    }

    // ================================
    // 409 - Conflicto con el estado actual del recurso (ej: transición de estado no permitida)
    // ================================
    @ExceptionHandler(ConflictException.class)
    public ResponseEntity<ApiError> handleConflict(ConflictException ex,
                                                   HttpServletRequest request) {

        ApiError error = new ApiError(
                LocalDateTime.now(),
                HttpStatus.CONFLICT.value(),
                "Conflicto de estado",
                ex.getMessage(),
                request.getRequestURI(),
                ex.getCode(),
                optionalDetails(ex.getDetails())
        );

        return ResponseEntity.status(HttpStatus.CONFLICT).body(error);
    }

    // ================================
    // Integridad de datos: 409 DATO_DUPLICADO / DATOS_INVALIDOS, 400 VALOR_DEMASIADO_LARGO
    // ================================
    @ExceptionHandler(DataIntegrityViolationException.class)
    public ResponseEntity<ApiError> handleDataIntegrity(DataIntegrityViolationException ex,
                                                        HttpServletRequest request) {

        var closure=closureFailure(ex,request);
        if(closure!=null) return closure;
        if (privatePhotoDeletionPending(ex)) {
            return ResponseEntity.status(HttpStatus.CONFLICT).body(new ApiError(
                    LocalDateTime.now(), HttpStatus.CONFLICT.value(), "Conflicto de datos",
                    "Eliminá primero las fotos privadas de la reparación e intentá nuevamente.",
                    request.getRequestURI(), "FOTOS_PRIVADAS_PENDIENTES", null));
        }
        // Los mensajes del driver pueden incluir valores del registro; no se vuelcan a logs.
        // Se clasifica por SQLState (estándar, no depende del texto ni del idioma del motor).
        String sqlState = sqlState(ex);
        log.warn("Violación de integridad de datos en {} (SQLState {}).", RequestRoute.of(request), sqlState);

        if (UNIQUE_VIOLATION.equals(sqlState)) {
            return integrity(HttpStatus.CONFLICT, "DATO_DUPLICADO",
                    "Ya existe un registro con esos datos (verificá teléfono o email).", request);
        }
        if (VALUE_TOO_LONG.equals(sqlState)) {
            return integrity(HttpStatus.BAD_REQUEST, "VALOR_DEMASIADO_LARGO",
                    "Uno de los textos es demasiado largo. Acortalo e intentá nuevamente.", request);
        }
        return integrity(HttpStatus.CONFLICT, "DATOS_INVALIDOS",
                "No se pudieron guardar los datos: no son compatibles con los que ya existen. "
                        + "Revisá la información e intentá nuevamente.", request);
    }

    /** SQLState estándar (SQL:2003), igual en PostgreSQL y en H2. */
    private static final String UNIQUE_VIOLATION = "23505";
    private static final String VALUE_TOO_LONG = "22001";

    private ResponseEntity<ApiError> integrity(HttpStatus status, String code, String message,
                                               HttpServletRequest request) {
        return ResponseEntity.status(status).body(new ApiError(
                LocalDateTime.now(), status.value(),
                status == HttpStatus.CONFLICT ? "Conflicto de datos" : "Solicitud inválida",
                message, request.getRequestURI(), code, null));
    }

    /** Primer SQLState informado en la cadena de causas (Hibernate lo repite del driver). */
    private static String sqlState(Throwable failure) {
        var seen = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<Throwable, Boolean>());
        for (Throwable current = failure; current != null && seen.add(current); current = current.getCause()) {
            String state = null;
            if (current instanceof java.sql.SQLException sql) {
                state = sql.getSQLState();
            } else if (current instanceof org.hibernate.JDBCException jdbc) {
                state = jdbc.getSQLState();
            }
            if (state != null && !state.isBlank()) {
                return state;
            }
        }
        return null;
    }

    private static boolean privatePhotoDeletionPending(Throwable failure) {
        var seen=java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<Throwable,Boolean>());
        for (Throwable current=failure; current!=null && seen.add(current); current=current.getCause()) {
            if(current instanceof org.hibernate.exception.ConstraintViolationException sql
                    && "23514".equals(sql.getSQLState())
                    && "foto_privada_borrado_pendiente".equals(sql.getConstraintName())) return true;
            if (privatePhotoDriverConstraint(current)) return true;
        }
        return false;
    }

    /** Driver is runtime-scoped: use only its typed diagnostic field, never its SQL/message text. */
    private static boolean privatePhotoDriverConstraint(Throwable failure) {
        if (!(failure instanceof java.sql.SQLException sql) || !"23514".equals(sql.getSQLState())
                || !"org.postgresql.util.PSQLException".equals(failure.getClass().getName())) return false;
        try {
            Object server=failure.getClass().getMethod("getServerErrorMessage").invoke(failure);
            if (server==null || !"org.postgresql.util.ServerErrorMessage".equals(server.getClass().getName())) return false;
            return "foto_privada_borrado_pendiente".equals(server.getClass().getMethod("getConstraint").invoke(server));
        } catch (ReflectiveOperationException | RuntimeException unavailable) {
            return false;
        }
    }

    // ================================
    // 400 - Tipo de parámetro inválido (ej: enum inexistente en query param)
    // ================================
    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ResponseEntity<ApiError> handleTypeMismatch(MethodArgumentTypeMismatchException ex,
                                                       HttpServletRequest request) {

        ApiError error = new ApiError(
                LocalDateTime.now(),
                HttpStatus.BAD_REQUEST.value(),
                "Parámetro inválido",
                "Valor inválido para el parámetro '" + ex.getName() + "'",
                request.getRequestURI(),
                "PARAMETRO_INVALIDO",
                null
        );

        return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(error);
    }

    // ================================
    // 400 - Falta un parámetro, header o parte de la ruta (o llegó en blanco)
    // ================================
    @ExceptionHandler(MissingRequestValueException.class)
    public ResponseEntity<ApiError> handleMissingValue(MissingRequestValueException ex, HttpServletRequest request) {
        return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(new ApiError(
                LocalDateTime.now(), HttpStatus.BAD_REQUEST.value(), "Parámetro inválido",
                "Falta un dato obligatorio en la solicitud.", request.getRequestURI(),
                "PARAMETRO_INVALIDO", null));
    }

    // ================================
    // 400 - Parámetro mal escrito en la dirección (por ejemplo "?=")
    // ================================
    @ExceptionHandler(org.apache.tomcat.util.http.InvalidParameterException.class)
    public ResponseEntity<ApiError> handleMalformedParameter(HttpServletRequest request) {
        return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(new ApiError(
                LocalDateTime.now(), HttpStatus.BAD_REQUEST.value(), "Parámetro inválido",
                "La dirección tiene un parámetro mal escrito.", request.getRequestURI(),
                "PARAMETRO_INVALIDO", null));
    }

    // ================================
    // 400 - Body JSON ilegible o enum inválido en el cuerpo
    // ================================
    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<ApiError> handleNotReadable(HttpMessageNotReadableException ex,
                                                      HttpServletRequest request) {

        ApiError error = new ApiError(
                LocalDateTime.now(),
                HttpStatus.BAD_REQUEST.value(),
                "Solicitud inválida",
                mensajeDeCuerpoInvalido(ex),
                request.getRequestURI(),
                "CUERPO_INVALIDO",
                null
        );

        return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(error);
    }

    private static String mensajeDeCuerpoInvalido(HttpMessageNotReadableException ex) {
        if (ex.getCause() instanceof MismatchedInputException causa
                && (causa.getTargetType() == Integer.class || causa.getTargetType() == int.class)
                && !causa.getPath().isEmpty() && causa.getPath().getLast().getPropertyName() != null) {
            return "El campo " + causa.getPath().getLast().getPropertyName() + " tiene que ser un número entero, sin decimales.";
        }
        return "El cuerpo de la solicitud es inválido o tiene un formato incorrecto.";
    }

    // ================================
    // 502 - Error con el proveedor de pagos (MercadoPago)
    // ================================
    @ExceptionHandler(PagoException.class)
    public ResponseEntity<ApiError> handlePago(PagoException ex,
                                               HttpServletRequest request) {

        log.error("Error con el proveedor de pagos en {}: {} (causa: {})", RequestRoute.of(request), ex.getMessage(),
                FailureCause.of(ex));

        ApiError error = new ApiError(
                LocalDateTime.now(),
                HttpStatus.BAD_GATEWAY.value(),
                "Error con el proveedor de pagos",
                ex.getMessage(),
                request.getRequestURI()
        );

        return ResponseEntity.status(HttpStatus.BAD_GATEWAY).body(error);
    }

    // ================================
    // 404 - Ruta inexistente (sin controller ni recurso estático)
    // ================================
    @ExceptionHandler({NoResourceFoundException.class, NoHandlerFoundException.class})
    public ResponseEntity<ApiError> handleUnmappedRoute(Exception ex,
                                                        HttpServletRequest request) {
        ApiError error = new ApiError(
                LocalDateTime.now(),
                HttpStatus.NOT_FOUND.value(),
                "Recurso no encontrado",
                "La ruta solicitada no existe.",
                request.getRequestURI()
        );
        return ResponseEntity.status(HttpStatus.NOT_FOUND).body(error);
    }

    // ================================
    // 405 - Método no permitido en una ruta existente
    // ================================
    @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
    public ResponseEntity<ApiError> handleMethodNotAllowed(HttpRequestMethodNotSupportedException ex,
                                                           HttpServletRequest request) {
        ApiError error = new ApiError(
                LocalDateTime.now(),
                HttpStatus.METHOD_NOT_ALLOWED.value(),
                "Método no permitido",
                "El método HTTP no está permitido para esta ruta.",
                request.getRequestURI()
        );
        var response = ResponseEntity.status(HttpStatus.METHOD_NOT_ALLOWED);
        if (ex.getSupportedHttpMethods() != null && !ex.getSupportedHttpMethods().isEmpty()) {
            response.allow(ex.getSupportedHttpMethods().toArray(new org.springframework.http.HttpMethod[0]));
        }
        return response.body(error);
    }

    // ================================
    // 400 - Orden pedido por un campo que no existe (?sort=foo,asc)
    // ================================
    @ExceptionHandler(org.springframework.dao.InvalidDataAccessApiUsageException.class)
    public ResponseEntity<ApiError> handleInvalidDataAccess(
            org.springframework.dao.InvalidDataAccessApiUsageException ex, HttpServletRequest request) {
        if (isOutOfRangePage(request)) {
            return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(new ApiError(
                    LocalDateTime.now(), HttpStatus.BAD_REQUEST.value(), "Parámetro inválido",
                    "La página pedida no existe.", request.getRequestURI(),
                    "PAGINA_INVALIDA", null));
        }
        if (hasInvalidSortExpression(request)
                || (request.getParameter("sort") != null && isUnknownSortProperty(ex))) {
            return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(new ApiError(
                    LocalDateTime.now(), HttpStatus.BAD_REQUEST.value(), "Parámetro inválido",
                    "No se puede ordenar por ese campo.", request.getRequestURI(),
                    "ORDEN_INVALIDO", null));
        }
        return handleGeneralError(ex, request);
    }

    /** Beyond this page the offset of the largest page size no longer fits in an int. */
    private static boolean isOutOfRangePage(HttpServletRequest request) {
        String page = request.getParameter("page");
        return page != null && page.matches("[0-9]{7,10}") && Long.parseLong(page) > 1_000_000;
    }

    /** Spring Data refuses anything that is not a plain property path, such as "id;drop". */
    private static boolean hasInvalidSortExpression(HttpServletRequest request) {
        String[] sorts = request.getParameterValues("sort");
        return sorts != null && java.util.Arrays.stream(sorts)
                .anyMatch(sort -> !sort.matches("[A-Za-z0-9_.,]*"));
    }

    /** Spring Data wraps Hibernate's unresolved sort path (or its own PropertyReferenceException). */
    private static boolean isUnknownSortProperty(Throwable failure) {
        var seen = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<Throwable, Boolean>());
        for (Throwable current = failure; current != null && seen.add(current); current = current.getCause()) {
            if (current instanceof org.springframework.data.core.PropertyReferenceException
                    || current instanceof org.hibernate.query.sqm.UnknownPathException) {
                return true;
            }
        }
        return false;
    }

    // ================================
    // 409 - Dos operaciones simultáneas sobre los mismos datos
    // ================================
    @ExceptionHandler(org.springframework.dao.ConcurrencyFailureException.class)
    public ResponseEntity<ApiError> handleSimultaneousChange(
            org.springframework.dao.ConcurrencyFailureException ex, HttpServletRequest request) {
        log.warn("Conflicto entre operaciones simultáneas en {} ({}).", RequestRoute.of(request),
                ex.getClass().getSimpleName());
        return integrity(HttpStatus.CONFLICT, "CAMBIO_SIMULTANEO",
                "Alguien cambió estos datos al mismo tiempo. Actualizá la pantalla e intentá nuevamente.", request);
    }

    // ================================
    // 500 - Excepciones no controladas
    // ================================
    @ExceptionHandler(Exception.class)
    public ResponseEntity<ApiError> handleGeneralError(Exception ex,
                                                       HttpServletRequest request) {

        var closure=closureFailure(ex,request);
        if(closure!=null) return closure;
        // Log completo del lado del servidor; al cliente NO se le filtra el detalle interno.
        if (DisconnectedClientHelper.isClientDisconnectedException(ex))
            log.info("El cliente cortó la conexión en {}", RequestRoute.of(request));
        else log.error("Error no controlado en {}", RequestRoute.of(request), ex);

        ApiError error = new ApiError(
                LocalDateTime.now(),
                HttpStatus.INTERNAL_SERVER_ERROR.value(),
                "Error interno del servidor",
                "Ocurrió un error inesperado. Intentá nuevamente más tarde.",
                request.getRequestURI()
        );

        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(error);
    }

    @ExceptionHandler({com.leonardorozza.mvgrreparacionesbackend.cuenta.closure.WorkshopClosureBlockedException.class,
            com.leonardorozza.mvgrreparacionesbackend.cuenta.closure.WorkshopClosureBusyException.class})
    public ResponseEntity<ApiError> handleClosure(RuntimeException failure,HttpServletRequest request) {
        return closureFailure(failure,request);
    }

    private ResponseEntity<ApiError> closureFailure(Throwable failure,HttpServletRequest request) {
        boolean blocked=failure instanceof com.leonardorozza.mvgrreparacionesbackend.cuenta.closure.WorkshopClosureBlockedException;
        boolean busy=failure instanceof com.leonardorozza.mvgrreparacionesbackend.cuenta.closure.WorkshopClosureBusyException;
        var seen=java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<Throwable,Boolean>());
        for(Throwable current=failure;current!=null && seen.add(current);current=current.getCause()) {
            if(current instanceof java.sql.SQLException sql) {
                blocked|="P0033".equals(sql.getSQLState());busy|="P0034".equals(sql.getSQLState());
            }
        }
        if(!blocked && !busy) return null;
        var status=blocked?HttpStatus.LOCKED:HttpStatus.SERVICE_UNAVAILABLE;
        return ResponseEntity.status(status).header("Cache-Control","private, no-store")
            .body(new ApiError(LocalDateTime.now(),status.value(),status.getReasonPhrase(),
              blocked?"El taller está en proceso de cierre.":"El taller tiene una operación en curso. Intentá nuevamente.",
              request.getRequestURI(),blocked?"CUENTA_EN_CIERRE":"CUENTA_NO_DISPONIBLE",null));
    }

    private Map<String, Object> optionalDetails(Map<String, Object> details) {
        return details == null || details.isEmpty() ? null : details;
    }

    private ResponseEntity<ApiError> archivoDemasiadoGrande(
            String message, HttpServletRequest request) {
        ApiError error = new ApiError(
                LocalDateTime.now(),
                HttpStatus.PAYLOAD_TOO_LARGE.value(),
                "Archivo demasiado grande",
                message,
                request.getRequestURI(),
                ArchivoDemasiadoGrandeException.CODE,
                null
        );
        return ResponseEntity.status(HttpStatus.PAYLOAD_TOO_LARGE).body(error);
    }
}
