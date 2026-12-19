-- Stage 3 of Ganancias: cost in dollars and suggested price.
--
-- dolar_cotizacion: retail dollar rate, seller average (central bank series 4), one row per published day.
-- Global reference data shared by every workshop: it has no taller_id and is not part of any workshop export or
-- erasure. Seeded with the last published days so the screen works even if the source is unreachable; a daily job
-- upserts what the source publishes. The upper bound keeps rate x cost inside NUMERIC(10,2) (9999.99 x 9999.99).
CREATE TABLE dolar_cotizacion (
    fecha          DATE          PRIMARY KEY,
    valor          NUMERIC(6, 2) NOT NULL,
    actualizado_at TIMESTAMP     NOT NULL,
    CONSTRAINT dolar_cotizacion_rango CHECK (valor BETWEEN 1 AND 9999.99)
);

INSERT INTO dolar_cotizacion (fecha, valor, actualizado_at) SELECT fecha, valor, CURRENT_TIMESTAMP FROM (VALUES
    (DATE '2026-12-03', 1641.17),
    (DATE '2026-12-04', 1643.94),
    (DATE '2026-12-09', 1647.32),
    (DATE '2026-12-10', 1653.75),
    (DATE '2026-12-11', 1654.49),
    (DATE '2026-12-14', 1654.51),
    (DATE '2026-12-15', 1653.98),
    (DATE '2026-12-16', 1646.68),
    (DATE '2026-12-17', 1644.69),
    (DATE '2026-12-18', 1649.18)
) AS semilla (fecha, valor);

-- Cost of an article in dollars. An article is priced in pesos (costo) or in dollars (costo_usd), never both:
-- the peso cost is then worked out on every read with the rate in use.
ALTER TABLE articulos ADD COLUMN costo_usd NUMERIC(10, 2);
ALTER TABLE articulos ADD CONSTRAINT articulos_costo_usd_no_negativo CHECK (costo_usd IS NULL OR costo_usd >= 0);
ALTER TABLE articulos ADD CONSTRAINT articulos_costo_en_pesos_o_dolares CHECK (costo IS NULL OR costo_usd IS NULL);

-- Workshop pricing settings (ADMIN only): an own dollar rate that wins over the official one, the day it was
-- set, and the markup on cost used for the suggested price. No default: until set there is no suggestion.
ALTER TABLE talleres ADD COLUMN dolar_propio NUMERIC(6, 2);
ALTER TABLE talleres ADD COLUMN dolar_propio_fecha DATE;
ALTER TABLE talleres ADD COLUMN recargo NUMERIC(6, 2);
ALTER TABLE talleres ADD CONSTRAINT talleres_dolar_propio_rango CHECK (dolar_propio IS NULL OR dolar_propio BETWEEN 1 AND 9999.99);
ALTER TABLE talleres ADD CONSTRAINT talleres_dolar_propio_con_fecha CHECK ((dolar_propio IS NULL) = (dolar_propio_fecha IS NULL));
ALTER TABLE talleres ADD CONSTRAINT talleres_recargo_rango CHECK (recargo IS NULL OR recargo BETWEEN 0 AND 1000);
