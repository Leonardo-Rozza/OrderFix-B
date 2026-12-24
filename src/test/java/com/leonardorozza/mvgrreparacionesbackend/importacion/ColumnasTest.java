package com.leonardorozza.mvgrreparacionesbackend.importacion;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/** Which column is which: a proposal the person confirms, so when in doubt it proposes nothing. */
class ColumnasTest {

    private static Columnas de(Object[]... filas) {
        return Columnas.de(PlanillaExcel.leer(Excel.con(filas), null));
    }

    @Test
    void recognizesTheUsualNames() {
        Columnas c = de(new Object[]{"Código", "Descripción", "Rubro", "Precio costo", "Precio venta", "Stock mínimo", "Existencia", "Notas"},
                new Object[]{"A1", "Funda", "Fundas", 1000, 1500, 2, 5, "x"});
        assertThat(c.filaTitulos()).isEqualTo(1);
        assertThat(c.propuesta()).isEqualTo(new Columnas.Propuesta(1, 3, 6, 4, 0, 2, false));
    }

    @Test
    void theArticleNameWinsOverItsDescription() {
        assertThat(de(new Object[]{"Descripción", "Artículo", "Costo"}, new Object[]{"larga", "Funda", 1}).propuesta().nombre()).isEqualTo(1);
    }

    @Test
    void skipsTheHeadingOfThePriceList() {
        Columnas c = de(new Object[]{"DISTRIBUIDORA SUR"}, new Object[]{"Lista de diciembre"},
                new Object[]{"Producto", "Costo USD"}, new Object[]{"Funda", 4});
        assertThat(c.filaTitulos()).isEqualTo(3);
        assertThat(c.propuesta().costo()).isEqualTo(1);
        assertThat(c.propuesta().dolares()).isTrue();
    }

    @Test
    void withoutTitlesItProposesNothingAndKeepsTheFirstRow() {
        Columnas c = de(new Object[]{"Funda", 1000}, new Object[]{"Cable", 500});
        assertThat(c.filaTitulos()).isZero();
        assertThat(c.propuesta()).isEqualTo(new Columnas.Propuesta(null, null, null, null, null, null, false));
    }
}
