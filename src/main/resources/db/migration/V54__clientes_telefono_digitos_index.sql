-- Customers are matched by the digits of their phone ("11 4000-2222" is "1140002222"). The phone stays
-- stored as typed; this expression index serves the lookup. Deliberately NOT unique: existing data may
-- already hold two customers with the same digits, and the service refuses new ones.
CREATE INDEX idx_clientes_taller_telefono_digitos
    ON clientes (taller_id, (regexp_replace(telefono, '[^0-9]', '', 'g')));
