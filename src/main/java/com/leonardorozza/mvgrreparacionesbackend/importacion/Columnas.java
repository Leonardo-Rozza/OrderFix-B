package com.leonardorozza.mvgrreparacionesbackend.importacion;

import com.leonardorozza.mvgrreparacionesbackend.shared.TextoBusqueda;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/**
 * Finds the row with the titles and proposes what each column is. The person confirms it, so a doubtful column is left
 * without a proposal.
 *
 * @param filaTitulos Excel number of the row with the titles, 0 when there is none
 */
record Columnas(int filaTitulos, Propuesta propuesta) {

    /** Column index of each piece of data, null when it was not recognized. {@code dolares}: the cost title says so. */
    record Propuesta(Integer nombre, List<Integer> sumarAlNombre, Integer costo, Integer stock, Integer precio, Integer codigo, Integer categoria,
                     boolean dolares) {

        private static final Propuesta NINGUNA = new Propuesta(null, List.of(), null, null, null, null, null, false);
    }

    /** Price lists start with the name of the business, the date, a phone… */
    private static final int FILAS_A_MIRAR = 30;
    private static final int LARGO_TITULO = 40;

    private static final Pattern OTRA_COSA = Pattern.compile(
            ".*\\b(min|minimo|minima|maximo|total|valor|valorizado|proveedor|cliente|fecha|iva|descuento)\\b.*");
    private static final Pattern CODIGO = Pattern.compile("(cod|codigo|sku|ean|ref|referencia)\\b.*");
    private static final Pattern COSTO = Pattern.compile(".*\\b(costo|costos|compra)\\b.*");
    private static final Pattern VENTA = Pattern.compile(".*\\b(venta|pvp|publico|minorista)\\b.*");
    private static final Pattern PRECIO = Pattern.compile("precios?( unitario| final| de lista| lista)?");
    private static final Pattern STOCK = Pattern.compile("(stock|existencias?|cantidad|cant|unidades|disponibles?)\\b.*");
    private static final Pattern CATEGORIA = Pattern.compile("(categorias?|rubros?|familia|grupo)\\b.*");
    private static final Pattern NOMBRE = Pattern.compile("(nombre|articulos?|productos?|items?|mercaderia|repuestos?)\\b.*");
    private static final Pattern DESCRIPCION = Pattern.compile("(descripcion|detalle)\\b.*");
    private static final Pattern MARCA_O_MODELO = Pattern.compile("(marca|modelo)s?\\b.*");
    private static final Pattern DOLARES = Pattern.compile(".*\\b(usd|us|u s|dolar|dolares)\\b.*");

    static Columnas de(PlanillaExcel planilla) {
        Columnas mejor = new Columnas(0, Propuesta.NINGUNA);
        int puntajeMejor = 0;
        for (PlanillaExcel.Fila fila : planilla.filas().stream().limit(FILAS_A_MIRAR).toList()) {
            List<String> titulos = titulos(fila);
            if (titulos == null) continue;
            Propuesta propuesta = proponer(titulos);
            int puntaje = puntaje(propuesta);
            if (puntaje > puntajeMejor) {
                mejor = new Columnas(fila.numero(), propuesta);
                puntajeMejor = puntaje;
            }
        }
        return mejor;
    }

    /** Null when the row has a number or a long text: those are data, not titles. */
    private static List<String> titulos(PlanillaExcel.Fila fila) {
        List<String> titulos = new ArrayList<>();
        for (Object celda : fila.celdas()) {
            if (celda == null) {
                titulos.add("");
            } else if (celda instanceof String texto && texto.length() <= LARGO_TITULO) {
                titulos.add(TextoBusqueda.normalizar(texto).replaceAll("[^a-z0-9]+", " ").strip());
            } else {
                return null;
            }
        }
        return titulos;
    }

    private static Propuesta proponer(List<String> titulos) {
        Integer nombre = null, descripcion = null, costo = null, stock = null, venta = null, precio = null;
        Integer codigo = null, categoria = null;
        List<Integer> marcaYModelo = new ArrayList<>();
        for (int i = 0; i < titulos.size(); i++) {
            String t = titulos.get(i);
            if (t.isEmpty() || OTRA_COSA.matcher(t).matches()) continue;
            if (CODIGO.matcher(t).matches()) codigo = primera(codigo, i);
            else if (COSTO.matcher(t).matches()) costo = primera(costo, i);
            else if (VENTA.matcher(t).matches()) venta = primera(venta, i);
            else if (PRECIO.matcher(t).matches()) precio = primera(precio, i);
            else if (STOCK.matcher(t).matches()) stock = primera(stock, i);
            else if (CATEGORIA.matcher(t).matches()) categoria = primera(categoria, i);
            else if (MARCA_O_MODELO.matcher(t).matches()) marcaYModelo.add(i);
            else if (NOMBRE.matcher(t).matches()) nombre = primera(nombre, i);
            else if (DESCRIPCION.matcher(t).matches()) descripcion = primera(descripcion, i);
        }
        // A lone "Precio" is the sale price in the workshop's file and the cost in the supplier's: not ours to decide.
        Integer precioVenta = venta != null ? venta : costo != null ? precio : null;
        Integer articulo = nombre != null ? nombre : descripcion;
        return new Propuesta(articulo, articulo == null ? List.of() : marcaYModelo.stream().limit(3).toList(), costo, stock, precioVenta, codigo, categoria,
                costo != null && DOLARES.matcher(titulos.get(costo)).matches());
    }

    private static Integer primera(Integer actual, int columna) {
        return actual != null ? actual : columna;
    }

    /** The article's name weighs more, so "Lista de compra" above the table does not win over its titles. */
    private static int puntaje(Propuesta p) {
        int puntaje = p.nombre() != null ? 3 : 0;
        for (Integer columna : new Integer[]{p.costo(), p.stock(), p.precio(), p.codigo(), p.categoria()}) {
            if (columna != null) puntaje++;
        }
        return puntaje;
    }
}
