package com.leonardorozza.mvgrreparacionesbackend.importacion;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.MediaType;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping(path = "/api/inventario/importacion", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
@RequiredArgsConstructor
@PreAuthorize("hasRole('ADMIN')")
@Tag(name = "Importación de artículos", description = "Artículos desde un Excel .xlsx (solo ADMIN)")
public class ImportacionArticulosController {

    private final ImportacionArticulosService service;

    @Operation(summary = "Leer el archivo y proponer qué es cada columna. No guarda nada")
    @PostMapping("/lectura")
    public LecturaResponse leer(@RequestPart(name = "file", required = false) MultipartFile file,
                                @RequestParam(required = false) Integer hoja) {
        return service.leer(file, hoja);
    }

    @Operation(summary = "Decir qué haría cada fila con las columnas elegidas. No guarda nada")
    @PostMapping("/revision")
    public RevisionResponse revisar(@RequestPart(name = "file", required = false) MultipartFile file,
                                    @Valid @RequestPart(name = "opciones", required = false) OpcionesImportacion opciones) {
        return service.revisar(file, opciones);
    }

    @Operation(summary = "Guardar los artículos nuevos y los cambios de costo")
    @PostMapping
    public RevisionResponse.Resultado importar(@RequestPart(name = "file", required = false) MultipartFile file,
                                               @Valid @RequestPart(name = "opciones", required = false) OpcionesImportacion opciones) {
        return service.importar(file, opciones);
    }
}
