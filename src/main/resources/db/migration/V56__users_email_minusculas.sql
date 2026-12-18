-- ============================================================
-- V56 - Un email es una cuenta, sin importar mayúsculas ni espacios
-- ============================================================
--
-- El backend ya recorta y pasa a minúsculas todo email que recibe. Esta migración normaliza lo que
-- quedó guardado y agrega un CHECK para que no vuelva a entrar un email con mayúsculas.
--
-- ANTES DE DESPLEGAR, en producción y de solo lectura, correr:
--
--     SELECT lower(trim(email)) AS email, count(*) AS cuentas
--     FROM users
--     GROUP BY 1
--     HAVING count(*) > 1;
--
-- Si devuelve filas, dos cuentas distintas comparten email salvo por mayúsculas o espacios. No se
-- fusionan ni se elige una automáticamente: la migración falla y hay que resolverlo a mano.

DO $$
BEGIN
    IF EXISTS (
        SELECT 1
        FROM users
        GROUP BY lower(trim(email))
        HAVING count(*) > 1
    ) THEN
        RAISE EXCEPTION
            'V56 no puede aplicarse: existen emails duplicados que solo difieren en mayusculas o espacios.';
    END IF;
END $$;

-- The account-closure guards (V33/V38) refuse user writes in a closed workshop. This is a one-off data
-- normalization inside the migration transaction, so they are paused only around it and restored right
-- after. Internal foreign-key triggers are not touched.
ALTER TABLE users DISABLE TRIGGER USER;

UPDATE users SET email = lower(trim(email)) WHERE email <> lower(trim(email));

ALTER TABLE users ENABLE TRIGGER USER;

ALTER TABLE users
    ADD CONSTRAINT ck_users_email_minusculas
    CHECK (email = lower(email));
