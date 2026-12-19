-- Unit cost of a used part, copied from the article when it is linked (a snapshot: the article's cost is
-- overwritten on every edit). Nullable and deliberately NOT backfilled: today's article cost may not be
-- what was paid for parts already used, so existing parts stay "without cost" until the owner confirms it.
ALTER TABLE repuestos ADD COLUMN costo NUMERIC(10, 2);

ALTER TABLE repuestos ADD CONSTRAINT repuestos_costo_no_negativo CHECK (costo IS NULL OR costo >= 0);
