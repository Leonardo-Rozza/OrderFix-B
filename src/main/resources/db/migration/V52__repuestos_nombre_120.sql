-- A part copies the name of its inventory article (up to 120 characters, V9), but the column kept the
-- 80 of V1. Widen it so the copy always fits.
ALTER TABLE repuestos ALTER COLUMN nombre TYPE VARCHAR(120);
