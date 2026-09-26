-- Add two categories without updating equipment rows or changing workshop guards.
ALTER TABLE public.equipos
    DROP CONSTRAINT ck_equipos_tipo,
    ADD CONSTRAINT ck_equipos_tipo CHECK (
        tipo IN ('CELULAR','NOTEBOOK','CONSOLA','PC_ESCRITORIO','MONITOR','TV','OTRO','TABLET','JOYSTICK'));
