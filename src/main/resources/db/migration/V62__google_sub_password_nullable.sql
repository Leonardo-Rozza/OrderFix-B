-- ============================================================
-- V62 - Inicio de sesión con Google
-- ============================================================
--
-- * users.password pasa a ser opcional: quien entra solo con Google no tiene contraseña hasta que la
--   crea con "Olvidé mi contraseña".
-- * users.google_sub guarda el identificador estable (claim "sub") de la cuenta de Google vinculada.
--   El email puede cambiar en Google; el sub no. Es único: una cuenta de Google, un usuario.
-- * Una cuenta siempre tiene alguna forma de entrar: contraseña o Google.
-- * Al dar de baja el perfil (V38) el usuario queda anónimo; su google_sub se libera para que esa
--   cuenta de Google pueda volver a registrarse. El trigger corre al final (zz_) para no alterar lo
--   que miran las guardas de V33/V38, que comparan el resto de las columnas.

ALTER TABLE users ALTER COLUMN password DROP NOT NULL;

ALTER TABLE users ADD COLUMN google_sub VARCHAR(255);

ALTER TABLE users ADD CONSTRAINT uq_users_google_sub UNIQUE (google_sub);
ALTER TABLE users ADD CONSTRAINT ck_users_google_sub_no_vacio CHECK (google_sub IS NULL OR length(btrim(google_sub)) > 0);
ALTER TABLE users ADD CONSTRAINT ck_users_credencial CHECK (password IS NOT NULL OR google_sub IS NOT NULL);

CREATE FUNCTION public.users_liberar_google_sub_v62() RETURNS trigger
LANGUAGE plpgsql AS $$
BEGIN
    IF NEW.google_sub IS NOT NULL AND NOT NEW.active AND NEW.password = '!'
       AND NEW.email LIKE '%@cuenta-eliminada.invalid' THEN
        NEW.google_sub := NULL;
    END IF;
    RETURN NEW;
END $$;

CREATE TRIGGER zz_users_liberar_google_sub_v62 BEFORE UPDATE ON public.users
    FOR EACH ROW EXECUTE FUNCTION public.users_liberar_google_sub_v62();
