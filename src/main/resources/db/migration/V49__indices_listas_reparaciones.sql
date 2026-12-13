-- Indices para las listas por taller de Reparaciones y Clientes (ver CONVENTIONS.md, "Persistencia").
--
-- reparaciones: filtro por estado (lista, conteos del dashboard) y la lista ordenada por id descendente.
-- clientes: la lista ordena por nombre dentro del taller.
--
-- Limite conocido: las busquedas de texto libre (LIKE '%q%') de clientes, equipos y reparaciones recorren
-- las filas del taller. Un indice pg_trgm las acelera, pero requiere CREATE EXTENSION pg_trgm; no se
-- habilita aqui para no atar el arranque a los permisos del usuario de la base. Pendiente de decision.

CREATE INDEX IF NOT EXISTS idx_reparaciones_taller_estado ON reparaciones (taller_id, estado, id DESC);
CREATE INDEX IF NOT EXISTS idx_reparaciones_taller_id ON reparaciones (taller_id, id DESC);
CREATE INDEX IF NOT EXISTS idx_clientes_taller_nombre ON clientes (taller_id, nombre);
