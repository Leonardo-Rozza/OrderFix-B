# Convenciones del backend

Este documento fija **un solo estilo** para todo el backend. El código existente no lo cumple completo:
cada módulo se alinea cuando se revisa (ver "Migración" al final). El código nuevo lo cumple desde el
primer commit.

Si una regla no sirve para un caso concreto, se documenta la excepción en el propio código con el motivo,
y se actualiza este archivo si la excepción se repite.

## Stack

- Java 21, Spring Boot 4, Maven (`./mvnw`).
- PostgreSQL en producción; Flyway para el esquema (`src/main/resources/db/migration`).
- Spring Data JPA para el acceso a datos; Spring Security con JWT (auth0 `java-jwt`).
- Lombok solo en entidades JPA.
- Tests: JUnit 5, AssertJ, Mockito, H2 para la regresión rápida y Testcontainers (PostgreSQL) para
  integración.

## Organización: un paquete por funcionalidad

El código se ordena por **lo que hace**, no por tipo técnico. Abrir `reparaciones/` tiene que mostrar todo
lo de reparaciones.

```
com.leonardorozza.mvgrreparacionesbackend
├── reparaciones/
│   ├── http/          # controllers, records de request/response, mapeo de errores propio
│   ├── persistence/   # entidades JPA, repositorios, stores JDBC justificados
│   ├── ReparacionService.java
│   ├── ReparacionMapper.java
│   └── EstadoReparacion.java      # dominio: enums, value objects, políticas
├── clientes/
├── equipos/
├── ...
└── shared/            # config, seguridad, tenant, errores, utilidades sin dominio
```

- La raíz del paquete tiene los servicios, el mapper y el dominio de la funcionalidad.
- `http/` es la única capa que conoce HTTP.
- `persistence/` es la única capa que conoce JPA o SQL.
- Los adaptadores a servicios externos (almacenamiento, email, pagos) van en su propio subpaquete con un
  puerto (interfaz), como `photos/storage/PrivatePhotoStorage`.
- Una funcionalidad usa a otra **a través de su servicio**, nunca de su repositorio. Si dos funcionalidades
  se necesitan mutuamente, la dependencia se corta con un evento o un puerto.

## Servicios

- Clases concretas `@Service`. **No** se crea una interfaz `XService` + `XServiceImpl` salvo que haya más de
  una implementación real o sea un puerto hacia infraestructura.
- `@Transactional` en los métodos públicos que escriben; `@Transactional(readOnly = true)` en los que leen.
- Las reglas de negocio viven en el servicio o en el dominio, no en el controller ni en el repositorio.

## Multi-taller (tenant)

- Los servicios obtienen el taller con `TenantService.currentTallerId()`. Los controllers no reciben ni pasan
  `tallerId`.
- Todo método de repositorio que lee o escribe datos de un taller filtra por taller (`...AndTallerId`).
- Un recurso de otro taller responde **404**, igual que uno inexistente.

## DTOs y mapeo

- Los DTOs son `record`, en el subpaquete `http/`, con nombre `<Cosa>Request` y `<Cosa>Response`.
- Los nombres de campos JSON no cambian al migrar: el frontend depende de ellos.
- El mapeo es manual, en un `<Funcionalidad>Mapper` con métodos estáticos. Nada de `toDTO` privados
  dispersos en los servicios.
- Sin MapStruct: el constructor del `record` ya obliga a completar cada campo, que es la misma garantía
  sin código generado. El único mapper MapStruct que queda es el de Repuestos: se
  reemplaza al migrar su módulo, y la dependencia se quita del `pom.xml` con el último.
- Una entidad JPA nunca sale por HTTP.

## Validación

- La forma del request se valida en el borde con Bean Validation (`@Valid`, `@NotBlank`, `@Size`...).
- Las reglas de negocio se validan en el servicio y lanzan una excepción del dominio **con código**.

## Errores

- Un solo cuerpo de error para toda la API: `ApiError` (`timestamp`, `status`, `error`, `message`, `path`,
  `code`, `details`), producido por `GlobalExceptionHandler`.
- Toda excepción de negocio lleva un `code` estable en mayúsculas (`REPARACION_NO_ENCONTRADA`,
  `TRANSICION_INVALIDA`). El frontend decide por `code`, nunca por el texto del mensaje.
- Un handler propio de la funcionalidad solo puede traducir sus excepciones al mismo `ApiError`. Nunca
  inventa otro formato ni captura `Exception` genérica.
- Los mensajes para el usuario van en español; los logs incluyen el `code`.

## Persistencia

- Spring Data JPA por defecto.
- `@ManyToOne` y `@OneToOne` siempre con `fetch = FetchType.LAZY`. Lo que una pantalla necesita se trae con
  `JOIN FETCH` o `@EntityGraph` en la consulta.
- `JdbcTemplate` solo para operaciones de conjunto o de bloqueo que JPA no expresa bien (`FOR UPDATE SKIP
  LOCKED`, borrados masivos, colas). Va en `persistence/` con un comentario que diga por qué.
- Cada filtro frecuente tiene su índice. Los índices de listas empiezan por `taller_id`
  (por ejemplo `(taller_id, estado)`).
- Las búsquedas de texto libre (`LIKE '%texto%'`) necesitan un índice `pg_trgm`. Si no lo tienen, se
  documenta el límite. Hoy lo tienen pendiente las búsquedas de Clientes, Equipos y Reparaciones (V49 lo
  anota); habilitar `pg_trgm` depende de los permisos del usuario de la base en producción.
- Las migraciones Flyway nunca se editan una vez publicadas: siempre una `V<n>` nueva.

## Listas y paginación

- Todo endpoint que devuelve una lista que crece con el uso es paginado (`Pageable`, tamaño por defecto 20,
  máximo 100).
- Las listas acotadas por naturaleza (estados, roles) pueden ser `List`, documentado en el método.
- Prohibido el N+1: los totales por fila se calculan en lote (por ejemplo `sumByReparacionIds`).

## Seguridad y autorización

- La autorización por rol se declara con `@PreAuthorize` en el controller.
- Rutas públicas solo en `SecurityConfig`, con el motivo en un comentario.

## Carga y robustez

- Toda llamada externa tiene timeout. Un email o una notificación no bloquea el request: va por outbox con
  worker, o después del commit fuera del hilo del request.
- El estado en memoria (rate limits, caches) se marca como "por instancia". Si la app corre con más de una
  instancia, ese estado pasa a la base o a un store compartido.
- Las tareas `@Scheduled` deben ser seguras con más de una instancia (bloqueo en base o `SKIP LOCKED`).

## Nombres e idioma

- El dominio y las rutas HTTP se nombran en español, como habla el taller: `Reparacion`, `Cobro`,
  `/api/reparaciones`.
- Los términos técnicos van en inglés (`Mapper`, `Store`, `Worker`, `Request`, `Response`).
- Excepción documentada: los módulos `cuenta/closure`, `cuenta/export`, `photos` y `consent` ya nacieron con
  nombres en inglés y se mantienen así. Renombrarlos no aporta valor y agrega riesgo.

## Tests

- Los tests replican el paquete de la funcionalidad.
- Unitarios para reglas de negocio y mappers.
- Integración HTTP por funcionalidad (flujo completo con seguridad y tenant), en `flows/` o en el paquete de
  la funcionalidad.
- Cada bug corregido deja un test que fallaba antes.
- Antes de pedir push: `./mvnw --batch-mode --no-transfer-progress clean verify -Pit-fast` en verde.

## Commits

- Conventional Commits, en inglés, sin atribución a IA.
- Una rama por trabajo. Un commit es una unidad revisable: código, tests y docs juntos.

## Migración

Cada módulo se migra a este estilo cuando se revisa, en su propia rama. Estado:

| Módulo | Estado |
| --- | --- |
| Reparaciones, Clientes, Equipos | migrado |
| Presupuestos | pendiente |
| Cobros, Caja, Datos de cobro | pendiente |
| Inventario, Repuestos | pendiente |
| Usuarios | pendiente |
| Dashboard | pendiente |
| Seguimiento, Emails | pendiente |
| Auth, Registro, Sesión, Planes, MercadoPago | pendiente |
| Cuenta, Fotos, Legales | ya por funcionalidad; falta unificar errores |
