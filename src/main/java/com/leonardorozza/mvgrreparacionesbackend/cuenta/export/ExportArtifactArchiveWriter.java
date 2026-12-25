package com.leonardorozza.mvgrreparacionesbackend.cuenta.export;

import com.fasterxml.jackson.core.JsonFactory;
import com.fasterxml.jackson.core.JsonToken;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.*;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/** Builds the permitted archive in memory, with generated paths and a manifest of the final bytes. */
final class ExportArtifactArchiveWriter {
    private static final JsonFactory JSON = new JsonFactory();
    private static final ObjectMapper MAPPER = new ObjectMapper(JSON);
    private static final int MAX_MANIFEST_BYTES = 8 * 1024 * 1024;
    private static final String README = """
            Exportación de datos de OrdenFix

            Tus datos están en datos-del-taller.xlsx, que se abre con Excel, Google Sheets o
            LibreOffice. La primera hoja dice qué tiene cada una: clientes, equipos, reparaciones,
            presupuestos, cobros, ventas, salidas, cierres de caja, inventario y el resto. Las hojas sin
            registros no aparecen.

            Las fotos están en archivos/fotos. La hoja Fotos indica a qué orden pertenece cada una.
            El QR de cobro, si cargaste uno, está en archivos.

            Son los datos registrados en la fecha que figura en la primera hoja. Incluyen los
            registros inactivos y los cobros, ventas, salidas y cierres anulados. Los números de más de 15 dígitos están como
            texto, porque Excel los redondea.

            No se incluyen contraseñas, PIN o patrón, códigos de seguimiento, claves internas ni las
            aceptaciones personales de otros usuarios. Las fotos vencidas, eliminadas o de un sistema
            anterior figuran en el Excel, sin la imagen.

            Los cobros son registros ingresados por el taller: OrdenFix no procesa pagos
            entre el taller y sus clientes ni emite comprobantes fiscales.

            manifest.json es para uso técnico: enumera cada archivo con su tamaño y SHA-256, para
            comprobar que el paquete está completo.%s
            """;
    private static final List<String> EXCLUSIONS = List.of(
            "Contraseñas, PIN/patrón y material de cifrado", "Tokens y código de seguimiento",
            "Aceptaciones personales de otros usuarios", "IP/UA y ledgers técnicos",
            "URLs y binarios legacy de origen no acreditado", "Claves, assets, leases y diagnósticos de proveedores",
            "Binarios de fotos no disponibles en el snapshot (vencidas, eliminadas o sin asociación vigente)"
    );

    private ExportArtifactArchiveWriter() { }

    static byte[] write(ExportSnapshot snapshot, List<ExportArtifactCodec.PhotoFile> providedPhotos) {
        ExportArtifactSnapshotCodec.validate(snapshot);
        try {
            if (providedPhotos == null || providedPhotos.size() != snapshot.pendingPhotos().size()) throw ExportArtifactCodec.invalid();
            Map<UUID, ExportArtifactCodec.PhotoFile> photos = new HashMap<>();
            for (var photo : List.copyOf(providedPhotos)) {
                if (photo == null || photos.putIfAbsent(photo.id(), photo) != null) throw ExportArtifactCodec.invalid();
            }
            long photoBytes = 0;
            List<ExportSnapshot.PendingPhoto> included = new ArrayList<>(); Set<UUID> missing = new LinkedHashSet<>();
            for (var expected : snapshot.pendingPhotos()) {
                var actual = photos.get(expected.id());
                if (actual != null && actual.isMissing()) { missing.add(expected.id()); continue; }
                included.add(expected);
                if (actual == null || actual.size() != expected.bytes()) throw ExportArtifactCodec.invalid();
                byte[] bytes = actual.content();
                try {
                    if (!ExportFile.digest(bytes).equals(expected.sha256()) || !imageSignature(expected.path(), bytes)) throw ExportArtifactCodec.invalid();
                } finally { Arrays.fill(bytes, (byte) 0); }
                photoBytes += actual.size();
                if (photoBytes > ExportArtifactCodec.MAX_PHOTO_BYTES) throw ExportArtifactCodec.capacity();
            }
            verifyPhotoMetadata(snapshot);
            List<ExportFile> files = new ArrayList<>(); long contentBytes = photoBytes;
            files.add(new ExportFile("LEEME.txt", "text/plain; charset=utf-8", -1, README.formatted(completeness(missing.size())).getBytes(StandardCharsets.UTF_8)));
            files.add(new ExportFile(ExportWorkbook.PATH, ExportWorkbook.MEDIA_TYPE, -1, ExportWorkbook.write(snapshot, missing, WorkshopExportSnapshotService.MAX_BYTES)));
            // The snapshot's JSON is the workbook's source and stays inside; documents and the QR go as they are.
            for (var file : snapshot.files()) if (!file.path().startsWith("datos/") && !file.path().equals("LEEME.txt")) files.add(file);
            for (var file : files) {
                contentBytes += file.size();
                if (contentBytes > ExportArtifactCodec.MAX_ARCHIVE_CONTENT_BYTES) throw ExportArtifactCodec.capacity();
            }
            byte[] manifest = manifest(snapshot, files, included, missing);
            if (manifest.length > ExportArtifactCodec.MAX_ARCHIVE_CONTENT_BYTES - contentBytes) throw ExportArtifactCodec.capacity();
            var output = new ExportBuffer(ExportArtifactCodec.MAX_CIPHERTEXT_BYTES - 128);
            try (var zip = new ZipOutputStream(output, StandardCharsets.UTF_8)) {
                for (var file : files) {
                    entry(zip, file.path()); file.writeTo(zip); zip.closeEntry();
                }
                for (var expected : included) {
                    entry(zip, expected.path()); byte[] bytes = photos.get(expected.id()).content();
                    try { zip.write(bytes); } finally { Arrays.fill(bytes, (byte) 0); }
                    zip.closeEntry();
                }
                entry(zip, "manifest.json"); zip.write(manifest); zip.closeEntry();
            } finally { Arrays.fill(manifest, (byte) 0); }
            return output.toByteArray();
        } catch (IOException | RuntimeException failure) {
            if (failure instanceof ExportPackageException known) throw known;
            throw ExportArtifactCodec.invalid();
        }
    }

    private static String completeness(int missing) {
        if (missing == 0) return " No hay archivos pendientes.";
        return "\n\n" + (missing == 1
                ? "Falta 1 foto: su archivo ya no existe en OrdenFix y no se puede recuperar.\nEn la hoja Fotos figura"
                : "Faltan " + missing + " fotos: sus archivos ya no existen en OrdenFix y no se pueden recuperar.\nEn la hoja Fotos figuran")
                + " como \"No está en el ZIP\". El resto de los datos está completo.";
    }

    /** Every row must agree with the images about to be included, and the other way round. */
    private static void verifyPhotoMetadata(ExportSnapshot snapshot) throws IOException {
        var original = snapshot.files().stream().filter(file -> file.path().equals("datos/fotos_privadas.json")).findFirst().orElseThrow(ExportArtifactCodec::invalid);
        var source = new ExportBuffer(WorkshopExportSnapshotService.MAX_BYTES); original.writeTo(source);
        Map<UUID, ExportSnapshot.PendingPhoto> expected = new HashMap<>();
        for (var photo : snapshot.pendingPhotos()) expected.put(photo.id(), photo);
        Set<UUID> seen = new HashSet<>(), included = new HashSet<>(); long records = 0;
        byte[] bytes = source.toByteArray();
        try (var parser = JSON.createParser(bytes)) {
            if (parser.nextToken() != JsonToken.START_ARRAY) throw ExportArtifactCodec.invalid();
            while (parser.nextToken() != JsonToken.END_ARRAY) {
                if (parser.currentToken() != JsonToken.START_OBJECT || ++records > 50_000) throw ExportArtifactCodec.invalid();
                var node = MAPPER.readTree(parser);
                if (!(node instanceof ObjectNode row)) throw ExportArtifactCodec.invalid();
                String textId = row.path("id").asText(); UUID id = UUID.fromString(textId);
                if (!id.toString().equals(textId) || !seen.add(id)) throw ExportArtifactCodec.invalid();
                String state = row.path("archivo_estado").asText();
                var photo = expected.get(id);
                if (photo != null) {
                    if (!state.equals("PENDIENTE_C") || !row.path("estado").asText().equals("ASOCIADA")
                            || row.path("reparacion_id").isMissingNode() || row.path("reparacion_id").isNull()
                            || !row.path("taller_id").asText().equals(Long.toString(snapshot.tallerId()))
                            || !row.path("sha256").asText().equals(photo.sha256()) || !row.path("bytes").asText().equals(Long.toString(photo.bytes()))
                            || !row.path("mime_type").asText().equals(photo.path().endsWith(".png") ? "image/png" : "image/jpeg")) throw ExportArtifactCodec.invalid();
                    included.add(id);
                } else if (!state.equals("NO_DISPONIBLE_EN_SNAPSHOT")) throw ExportArtifactCodec.invalid();
            }
            if (parser.nextToken() != null || records != original.records() || !included.equals(expected.keySet())) throw ExportArtifactCodec.invalid();
        } finally { Arrays.fill(bytes, (byte) 0); }
    }

    private static byte[] manifest(ExportSnapshot snapshot, List<ExportFile> files, List<ExportSnapshot.PendingPhoto> included, Set<UUID> missing) throws IOException {
        var output = new ExportBuffer(MAX_MANIFEST_BYTES);
        try (var json = JSON.createGenerator(output)) {
            json.writeStartObject(); json.writeStringField("formato", "ordenfix-export/2");
            json.writeStringField("fase", "PAQUETE_COMPLETO"); json.writeBooleanField("exportacion_integral_completa", missing.isEmpty());
            json.writeStringField("alcance", "Datos del taller y fotos privadas disponibles y autorizadas; las exclusiones se detallan abajo.");
            json.writeStringField("observado_en", snapshot.observedAt().toString());
            json.writeStringField("taller_id", Long.toString(snapshot.tallerId())); json.writeStringField("solicitante_id", Long.toString(snapshot.actorId()));
            json.writeArrayFieldStart("archivos");
            for (var file : files) {
                json.writeStartObject(); json.writeStringField("ruta", file.path()); json.writeStringField("tipo", file.mediaType());
                json.writeNumberField("bytes", file.size()); json.writeStringField("sha256", file.sha256());
                if (file.records() >= 0) json.writeNumberField("registros", file.records());
                json.writeEndObject();
            }
            for (var photo : included) {
                json.writeStartObject(); json.writeStringField("ruta", photo.path());
                json.writeStringField("foto_id", photo.id().toString());
                json.writeStringField("tipo", photo.path().endsWith(".png") ? "image/png" : "image/jpeg");
                json.writeNumberField("bytes", photo.bytes()); json.writeStringField("sha256", photo.sha256()); json.writeEndObject();
            }
            json.writeEndArray(); json.writeArrayFieldStart("archivos_pendientes"); json.writeEndArray();
            json.writeArrayFieldStart("fotos_sin_archivo"); for (var id : missing) json.writeString(id.toString()); json.writeEndArray();
            json.writeArrayFieldStart("exclusiones"); for (var exclusion : EXCLUSIONS) json.writeString(exclusion);
            json.writeEndArray(); json.writeEndObject();
        }
        return output.toByteArray();
    }
    private static boolean imageSignature(String path, byte[] bytes) {
        if (path.endsWith(".png")) return Arrays.equals(Arrays.copyOf(bytes, 8), new byte[]{(byte) 137, 80, 78, 71, 13, 10, 26, 10});
        return bytes.length >= 3 && bytes[0] == (byte) 0xff && bytes[1] == (byte) 0xd8 && bytes[2] == (byte) 0xff;
    }
    private static void entry(ZipOutputStream zip, String path) throws IOException {
        var entry = new ZipEntry(path); entry.setTimeLocal(LocalDateTime.of(1980, 1, 1, 0, 0)); zip.putNextEntry(entry);
    }
}
