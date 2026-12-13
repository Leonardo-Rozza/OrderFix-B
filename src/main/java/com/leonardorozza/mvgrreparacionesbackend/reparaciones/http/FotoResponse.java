package com.leonardorozza.mvgrreparacionesbackend.reparaciones.http;

import com.leonardorozza.mvgrreparacionesbackend.reparaciones.MomentoFoto;

public record FotoResponse(String url, MomentoFoto momento) {
}
