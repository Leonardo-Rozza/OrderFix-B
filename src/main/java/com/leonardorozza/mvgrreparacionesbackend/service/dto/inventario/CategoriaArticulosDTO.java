package com.leonardorozza.mvgrreparacionesbackend.service.dto.inventario;

/** A category in use and how many articles have it, archived ones included. */
public record CategoriaArticulosDTO(String nombre, long articulos) {
}
