package com.leonardorozza.mvgrreparacionesbackend.importacion;

import com.leonardorozza.mvgrreparacionesbackend.service.dto.inventario.ArticuloRequestDTO;
import com.leonardorozza.mvgrreparacionesbackend.shared.Textos;
import com.leonardorozza.mvgrreparacionesbackend.importacion.OpcionesImportacion.Moneda;
import com.leonardorozza.mvgrreparacionesbackend.importacion.RevisionResponse.Estado;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.Articulo;
import com.leonardorozza.mvgrreparacionesbackend.service.precios.PrecioSugerido;
import com.leonardorozza.mvgrreparacionesbackend.service.precios.PreciosContexto;
import com.leonardorozza.mvgrreparacionesbackend.shared.TextoBusqueda;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import java.util.regex.Pattern;

/**
 * Decides what each row does. The review and the import use this same class, so what is confirmed is what was shown.
 * One instance per file: it remembers the rows already seen.
 */
final class RevisorDeFilas {

    private static final BigDecimal MAXIMO_PESOS = new BigDecimal("99999999.99");
    private static final BigDecimal MAXIMO_USD = new BigDecimal("9999.99");
    private static final BigDecimal MAXIMO_STOCK = BigDecimal.valueOf(ArticuloRequestDTO.STOCK_MAXIMO);
    private static final Pattern ERROR_DE_EXCEL = Pattern.compile("#(N/A|N/D|REF!|¡REF!|VALUE!|¡VALOR!|NAME\\?|¿NOMBRE\\?|DIV/0!|¡DIV/0!|NULL!|NUM!)");

    /** What Excel makes of "10.5" or "12-5" when it takes them for a day. */
    private static final Pattern FECHA = Pattern.compile("fecha|\\d{2}/\\d{2}/\\d{4}");
    private static final Pattern TOTAL = Pattern.compile("sub ?total(es)?\\b.*|total(es)?( general| final| stock| costos?| inventario)?\\s*:?");

    /** @param existente the stored article, null when the row is a new one or has a problem */
    record Decision(RevisionResponse.Fila fila, Articulo existente, String codigo, String categoria) {
    }

    /** Why a row is left out, in words for the person. */
    private static final class Problema extends RuntimeException {
        Problema(String motivo) {
            super(motivo, null, false, false);
        }
    }

    private final OpcionesImportacion opciones;
    private final PreciosContexto precios;
    private final Map<String, List<Articulo>> porCodigo = new HashMap<>();
    private final Map<String, List<Articulo>> porNombre = new HashMap<>();
    /** Spelling in use of each category, so "baterias" joins the "Baterías" that already exists. */
    private final Map<String, String> categorias = new HashMap<>();
    private final Map<Object, Integer> vistas = new HashMap<>();
    /** The costs in dollars say so in their cell, so a lone "$" among them is pesos. */
    private boolean dolaresEscritos;

    RevisorDeFilas(OpcionesImportacion opciones, PreciosContexto precios, List<Articulo> articulos) {
        this.opciones = opciones;
        this.precios = precios;
        for (Articulo a : articulos) {
            porNombre.computeIfAbsent(clave(a.getNombre()), k -> new ArrayList<>()).add(a);
            if (a.getSku() != null && !a.getSku().isBlank()) {
                porCodigo.computeIfAbsent(clave(a.getSku()), k -> new ArrayList<>()).add(a);
            }
            if (a.getCategoria() != null) {
                categorias.putIfAbsent(clave(a.getCategoria()), a.getCategoria());
            }
        }
    }

    List<Decision> revisar(PlanillaExcel planilla) {
        int titulos = Columnas.de(planilla).filaTitulos();
        dolaresEscritos = planilla.filas().stream().filter(f -> f.numero() > titulos)
                .anyMatch(f -> NumeroEscrito.diceDolares(f.celda(opciones.costo())));
        return planilla.filas().stream().filter(f -> f.numero() > titulos).map(this::decidir).toList();
    }

    private Decision decidir(PlanillaExcel.Fila fila) {
        String nombre = nombre(fila);
        try {
            if (nombre == null) {
                throw new Problema("Falta el nombre del artículo.");
            }
            if (TOTAL.matcher(clave(nombre)).matches()) {
                throw new Problema("Parece el total de la lista, no un artículo.");
            }
            String codigo = texto(fila, opciones.codigo(), 60, "El código");
            if (nombre.length() > 120) {
                throw new Problema("El nombre es muy largo: entran hasta 120 letras.");
            }
            Articulo existente = buscar(nombre, codigo);
            exigirPrimeraVez(fila.numero(), nombre, codigo, existente);
            BigDecimal costo = monto(fila, opciones.costo(), "costo",
                    opciones.moneda() == Moneda.USD ? MAXIMO_USD : MAXIMO_PESOS);
            return existente == null ? nuevo(fila, nombre, codigo, costo) : cambio(fila, existente, costo);
        } catch (Problema problema) {
            return new Decision(new RevisionResponse.Fila(fila.numero(), Estado.PROBLEMA, nombre, null, null, null, null,
                    null, null, false, null, problema.getMessage()), null, null, null);
        }
    }

    private Decision nuevo(PlanillaExcel.Fila fila, String nombre, String codigo, BigDecimal costo) {
        String escrito = texto(fila, opciones.categoria(), 40, "La categoría");
        String categoria = escrito;
        BigDecimal delArchivo = monto(fila, opciones.precio(), "precio de venta", MAXIMO_PESOS);
        int stock = stock(fila);
        BigDecimal precio = delArchivo != null ? delArchivo : sugerido(costo);
        if (categoria != null) {
            categoria = categorias.computeIfAbsent(clave(categoria), k -> escrito);
        }
        boolean usd = opciones.moneda() == Moneda.USD;
        return new Decision(new RevisionResponse.Fila(fila.numero(), Estado.NUEVO, nombre, usd ? null : costo,
                usd ? costo : null, null, null, precio, null, delArchivo == null && precio != null, stock, null),
                null, codigo, categoria);
    }

    private Decision cambio(PlanillaExcel.Fila fila, Articulo a, BigDecimal costo) {
        boolean usd = opciones.moneda() == Moneda.USD;
        boolean cambiaCosto = costo != null && !iguales(costo, usd ? a.getCostoUsd() : a.getCosto());
        BigDecimal delArchivo = opciones.cambiarPrecio()
                ? monto(fila, opciones.precio(), "precio de venta", MAXIMO_PESOS) : null;
        BigDecimal sugerido = opciones.cambiarPrecio() && cambiaCosto ? sugerido(costo) : null;
        BigDecimal precio = delArchivo != null ? delArchivo
                : PrecioSugerido.sube(a.getPrecio(), sugerido) ? sugerido : null;
        boolean cambiaPrecio = precio != null && !iguales(precio, a.getPrecio());
        BigDecimal pesos = cambiaCosto ? (usd ? null : costo) : a.getCosto();
        BigDecimal dolares = cambiaCosto ? (usd ? costo : null) : a.getCostoUsd();
        return new Decision(new RevisionResponse.Fila(fila.numero(),
                cambiaCosto || cambiaPrecio ? Estado.CAMBIA : Estado.IGUAL, a.getNombre(), pesos, dolares,
                cambiaCosto ? a.getCosto() : null, cambiaCosto ? a.getCostoUsd() : null,
                cambiaPrecio ? precio : a.getPrecio(), cambiaPrecio ? a.getPrecio() : null,
                cambiaPrecio && delArchivo == null, null, null), a, null, null);
    }

    /** The code decides when there is one; otherwise the name. A doubt is told, not resolved. */
    private Articulo buscar(String nombre, String codigo) {
        List<Articulo> mismoCodigo = codigo == null ? List.of() : porCodigo.getOrDefault(clave(codigo), List.of());
        List<Articulo> encontrados = mismoCodigo.isEmpty() ? porNombre.getOrDefault(clave(nombre), List.of()) : mismoCodigo;
        if (encontrados.isEmpty()) {
            return null;
        }
        if (encontrados.size() > 1) {
            throw new Problema("Tenés más de uno con " + (mismoCodigo.isEmpty() ? "ese nombre" : "ese código")
                    + " y no sabemos cuál es. Cambialo desde Inventario.");
        }
        Articulo a = encontrados.getFirst();
        if (mismoCodigo.isEmpty() && codigo != null && a.getSku() != null && !a.getSku().isBlank()) {
            throw new Problema("Ya tenés un artículo con ese nombre y otro código (" + a.getSku() + ").");
        }
        if (!a.isActivo()) {
            throw new Problema("Lo tenés archivado. Reactivalo desde Inventario y volvé a subir el archivo.");
        }
        return a;
    }

    /** Two rows with the same name are two articles only when their codes say so. */
    private void exigirPrimeraVez(int numero, String nombre, String codigo, Articulo existente) {
        List<Object> claves = new ArrayList<>();
        if (existente != null) claves.add(existente.getId());
        if (codigo != null) claves.add("c:" + clave(codigo));
        else claves.add("n:" + clave(nombre));
        Integer anterior = claves.stream().map(vistas::get).filter(Objects::nonNull).findFirst().orElse(null);
        if (anterior != null) {
            throw new Problema("Está repetido: ya aparece en la fila " + anterior + ".");
        }
        claves.forEach(c -> vistas.put(c, numero));
    }

    private BigDecimal sugerido(BigDecimal costo) {
        BigDecimal enPesos = opciones.moneda() == Moneda.USD
                ? precios.costoEnPesos(null, costo) : precios.costoEnPesos(costo, null);
        return PrecioSugerido.calcular(enPesos, precios.recargo());
    }

    /** Brand and model complete the name unless it already says them. */
    private String nombre(PlanillaExcel.Fila fila) {
        String nombre = conLetras(fila.texto(opciones.nombre()));
        if (nombre == null) return null;
        StringBuilder completo = new StringBuilder(nombre);
        for (Integer columna : opciones.columnasDelNombre()) {
            String parte = conLetras(fila.texto(columna));
            if (parte != null && !(" " + clave(completo.toString()) + " ").contains(" " + clave(parte) + " ")) {
                completo.append(' ').append(parte);
            }
        }
        return completo.toString();
    }

    /** Null for what says nothing: an Excel error, "-----", "***". */
    private static String conLetras(String texto) {
        return texto == null || ERROR_DE_EXCEL.matcher(texto).matches()
                || texto.codePoints().noneMatch(Character::isLetterOrDigit) ? null : texto;
    }

    /** Zero is "not known": a cost of zero would turn the whole price into profit. */
    private BigDecimal monto(PlanillaExcel.Fila fila, Integer columna, String que, BigDecimal maximo) {
        boolean usd = maximo.equals(MAXIMO_USD);
        Object celda = fila.celda(columna);
        if (!usd && NumeroEscrito.diceDolares(celda)) {
            throw new Problema("El " + que + " está en dólares (" + recortado(fila.texto(columna)) + ") y "
                    + (que.equals("costo") ? "elegiste pesos." : "va en pesos."));
        }
        if (usd && (NumeroEscrito.dicePesos(celda) || dolaresEscritos && NumeroEscrito.soloSigno(celda))) {
            throw new Problema("El costo está en pesos (" + recortado(fila.texto(columna)) + ") y elegiste dólares.");
        }
        BigDecimal valor = numero(fila, columna, que, usd ? NumeroEscrito::leer : NumeroEscrito::leerPesos);
        if (valor == null) return null;
        if (valor.signum() < 0) throw new Problema("El " + que + " no puede ser negativo.");
        if (valor.compareTo(maximo) > 0) {
            throw new Problema(usd
                    ? "El costo es muy alto para estar en dólares. ¿No está en pesos?" : "El " + que + " es demasiado alto.");
        }
        BigDecimal redondeado = valor.setScale(2, RoundingMode.HALF_UP);
        return redondeado.signum() == 0 ? null : redondeado;
    }

    private int stock(PlanillaExcel.Fila fila) {
        BigDecimal valor = numero(fila, opciones.stock(), "stock", NumeroEscrito::leerCantidad);
        if (valor == null) return 0;
        if (valor.signum() < 0) throw new Problema("El stock no puede ser negativo.");
        if (valor.compareTo(MAXIMO_STOCK) > 0) throw new Problema("El stock es demasiado alto.");
        if (valor.stripTrailingZeros().scale() > 0) throw new Problema("El stock tiene que ser un número entero.");
        return valor.intValueExact();
    }

    private static BigDecimal numero(PlanillaExcel.Fila fila, Integer columna, String que, Function<Object, BigDecimal> leer) {
        try {
            return leer.apply(fila.celda(columna));
        } catch (NumberFormatException e) {
            String escrito = fila.texto(columna);
            throw new Problema(FECHA.matcher(escrito).matches()
                    ? "Excel guardó el " + que + " como una fecha (" + escrito + "). Escribilo de nuevo como número."
                    : "No entendimos el " + que + ": «" + recortado(escrito) + "».");
        }
    }

    private static String texto(PlanillaExcel.Fila fila, Integer columna, int maximo, String que) {
        String valor = conLetras(fila.texto(columna));
        if (valor != null && FECHA.matcher(valor).matches()) {
            throw new Problema("Excel guardó como una fecha (" + valor + ") lo que va en " + que.toLowerCase(Locale.ROOT) + ".");
        }
        if (valor != null && valor.length() > maximo) {
            throw new Problema(que + " es muy largo: entran hasta " + maximo + " letras.");
        }
        return valor;
    }

    private static String recortado(String texto) {
        return texto.length() > 30 ? texto.substring(0, 30) + "…" : texto;
    }

    private static boolean iguales(BigDecimal a, BigDecimal b) {
        return b != null && a.compareTo(b) == 0;
    }

    private static String clave(String texto) {
        // An article loaded before emojis were refused still matches its row.
        String limpio = Textos.sinEmojis(texto);
        return TextoBusqueda.normalizar(limpio == null ? texto : limpio);
    }
}
