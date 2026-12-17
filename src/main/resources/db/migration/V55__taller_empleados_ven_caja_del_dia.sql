-- Workshop switch: when TRUE, employees (role USER) can see today's caja. Off by default, so existing
-- workshops keep the caja visible to the owner only. Only an ADMIN can change it.
ALTER TABLE talleres ADD COLUMN empleados_ven_caja_del_dia BOOLEAN NOT NULL DEFAULT FALSE;
