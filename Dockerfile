# ============================
#       BUILD STAGE
# ============================
FROM maven:3.10.2-eclipse-temurin-27 AS build

WORKDIR /app

# Copiar solo el pom.xml primero → permite usar la cache
COPY pom.xml .

# Descargar dependencias sin compilar
RUN mvn -q -DskipTests dependency:go-offline

# Copiar el código fuente
COPY src ./src

# Compilar (los tests corren en CI/local, no se duplican dentro del build de la imagen)
RUN mvn -q -DskipTests -Dmaven.test.skip=true package

# El Dockerfile genera su propio JAR: verificar ese artefacto, además del gate Maven de CI.
RUN set -eu; \
    entries="$(mktemp)"; \
    trap 'rm -f "$entries"' EXIT; \
    for artifact in target/*.jar; do \
      jar tf "$artifact" > "$entries"; \
      if grep -Eq '(^|/)(application-secret\.properties|application-(local|dev|prod)\.(properties|ya?ml))$' "$entries"; then \
        echo "El artefacto contiene configuracion local o secretos; se cancela el build." >&2; \
        exit 1; \
      fi; \
    done; \
    jar tf target/mvgr-reparaciones-backend-0.0.1-SNAPSHOT.jar > "$entries"; \
    grep -Fxq 'BOOT-INF/classes/db/migration/V38__supresion_perfil_cuenta.sql' "$entries"

# ============================
#        RUN STAGE
# ============================
FROM eclipse-temurin:21-jre

WORKDIR /app

COPY --from=build /app/target/mvgr-reparaciones-backend-0.0.1-SNAPSHOT.jar app.jar

# Correr sin privilegios
RUN useradd --system --no-create-home appuser
USER appuser

EXPOSE 8080

# Zona del negocio: los timestamps de auditoría (createdAt, fechas de cobro) son LocalDateTime en la
# zona del JVM. Sin esto la imagen corre en UTC y un cobro de las 21:41 en Argentina queda con fecha
# del día siguiente. user.timezone usa la base de zonas de la propia JVM (no depende de tzdata del SO).
ENV TZ=America/Argentina/Buenos_Aires

# MaxRAMPercentage=75: en una instancia de 512 MB el default de la JVM (25%)
# deja un heap de ~128 MB, demasiado chico para Spring Boot.
#
# ExitOnOutOfMemoryError: sin memoria la JVM queda viva pero sin responder; al salir, la plataforma la reinicia.
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=75.0", "-XX:+ExitOnOutOfMemoryError", "-Duser.timezone=America/Argentina/Buenos_Aires", "-jar", "app.jar"]
