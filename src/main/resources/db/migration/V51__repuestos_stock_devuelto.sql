-- A repair part that came from inventory consumes stock when it is posted. When its order is cancelled the
-- stock goes back and the part stays on the order as a record; this flag marks it so it is never returned
-- twice. Existing rows keep FALSE (no cancelled order ever returned stock before).
ALTER TABLE repuestos ADD COLUMN stock_devuelto BOOLEAN NOT NULL DEFAULT FALSE;
