-- Category of an article, for the product report and its filter. Optional and free text: the workshop names its own.
-- Case and accents are unified by the application, which reuses the spelling the workshop already has.
ALTER TABLE articulos ADD COLUMN categoria VARCHAR(40);
ALTER TABLE articulos ADD CONSTRAINT articulos_categoria_no_vacia CHECK (categoria IS NULL OR btrim(categoria) <> '');

-- "What to buy again" reads the stock changes of a workshop by date; the V53 index starts with the article.
CREATE INDEX idx_movimientos_stock_taller_fecha ON movimientos_stock (taller_id, created_at);
