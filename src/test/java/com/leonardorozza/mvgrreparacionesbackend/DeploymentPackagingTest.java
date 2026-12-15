package com.leonardorozza.mvgrreparacionesbackend;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.TimeUnit;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;

/** Runs the actual Dockerfile artifact guard against synthetic archives, without Docker or networking. */
class DeploymentPackagingTest {
    private static final String MAIN = "mvgr-reparaciones-backend-0.0.1-SNAPSHOT.jar";
    private static final String MIGRATION = "BOOT-INF/classes/db/migration/V38__supresion_perfil_cuenta.sql";
    @TempDir Path workspace;

    @Test void copiesOnlyTheMainApplicationArtifact() throws Exception {
        assertThat(Files.readString(Path.of("Dockerfile")))
                .contains("COPY --from=build /app/target/" + MAIN + " app.jar")
                .doesNotContain("COPY --from=build /app/target/*.jar");
    }

    /** Audit timestamps are LocalDateTime in the JVM zone: production must run in the business zone, not UTC. */
    @Test void runsTheJvmInTheBusinessTimeZone() throws Exception {
        assertThat(Files.readString(Path.of("Dockerfile")))
                .contains("\"-Duser.timezone=America/Argentina/Buenos_Aires\"")
                .contains("ENV TZ=America/Argentina/Buenos_Aires");
    }

    @Test void acceptsAllCleanArtifactsIncludingNamesWithSpaces() throws Exception {
        cleanArtifacts();
        archive("extra artifact.jar", "safe.txt");
        assertThat(runGuard()).isZero();
    }

    @ParameterizedTest @ValueSource(strings = {"application-secret.properties",
            "BOOT-INF/classes/application-local.properties", "BOOT-INF/classes/application-dev.yml",
            "BOOT-INF/classes/application-prod.yaml"})
    void rejectsForbiddenConfigurationInAnyArtifact(String entry) throws Exception {
        for (String name : new String[]{MAIN, "tool-recovery-cli.jar"}) {
            cleanArtifacts();
            archive(name, MIGRATION, entry);
            assertThat(runGuard()).as("forbidden entry in %s", name).isNotZero();
        }
    }

    @ParameterizedTest @ValueSource(strings = {MAIN, "tool-recovery-cli.jar"})
    void rejectsEveryUnreadableArtifact(String name) throws Exception {
        cleanArtifacts();
        Files.writeString(workspace.resolve("target").resolve(name), "not a zip archive");
        assertThat(runGuard()).isNotZero();
    }

    @Test void rejectsMissingArtifacts() throws Exception {
        Files.createDirectories(workspace.resolve("target"));
        assertThat(runGuard()).isNotZero();
    }

    @Test void rejectsMissingMainJarEvenWhenCliJarsExist() throws Exception {
        cleanArtifacts();
        Files.delete(workspace.resolve("target").resolve(MAIN));
        assertThat(runGuard()).isNotZero();
    }

    @Test void rejectsMainJarWithoutV38EvenWhenCliContainsIt() throws Exception {
        cleanArtifacts();
        archive(MAIN, "safe.txt");
        archive("tool-recovery-cli.jar", MIGRATION);
        assertThat(runGuard()).isNotZero();
    }

    private void cleanArtifacts() throws Exception {
        archive(MAIN, MIGRATION);
        archive("tool-recovery-cli.jar", "safe.txt");
    }

    private void archive(String name, String... entries) throws Exception {
        Path target = Files.createDirectories(workspace.resolve("target"));
        try (var jar = new JarOutputStream(Files.newOutputStream(target.resolve(name)))) {
            for (String entry : entries) {
                jar.putNextEntry(new JarEntry(entry));
                jar.write("synthetic fixture".getBytes(java.nio.charset.StandardCharsets.UTF_8));
                jar.closeEntry();
            }
        }
    }

    private int runGuard() throws Exception {
        var blocks = Pattern.compile("(?ms)^RUN (.*?)(?=\\n\\n|\\z)")
                .matcher(Files.readString(Path.of("Dockerfile")));
        String guard = null;
        while (blocks.find()) if (blocks.group(1).contains("jar tf")) guard = blocks.group(1);
        assertThat(guard).as("Docker artifact guard").isNotNull();
        var builder = new ProcessBuilder("/bin/sh", "-c", guard).directory(workspace.toFile())
                .redirectErrorStream(true).redirectOutput(workspace.resolve("guard.log").toFile());
        builder.environment().put("PATH", Path.of(System.getProperty("java.home"), "bin")
                + ":" + builder.environment().getOrDefault("PATH", "/usr/bin:/bin"));
        Process process = builder.start();
        try {
            assertThat(process.waitFor(15, TimeUnit.SECONDS)).as("bounded artifact inspection").isTrue();
            return process.exitValue();
        } finally {
            if (process.isAlive()) process.destroyForcibly().waitFor();
        }
    }
}
