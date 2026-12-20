# Sign in with Google

Owner request 2026-12-20 ("así la armamos"). OAuth Web client created by the owner in Google Auth Platform:
client ID `506922273475-0np45kr2is6bjlqm45756ipjqtai5tqb.apps.googleusercontent.com` (public by design; no client
secret is used). Origins: https://www.orden-fix.com.ar, https://orden-fix.com.ar, http://localhost:5173.
Branches: `feat/google-login` in both repos. TDD on (project rule), runners: backend `./mvnw` with JDK 21, frontend
Vitest + Docker Playwright. Gentle AI review is off clone-local (owner decision); ordinary checks apply.

## Decisions (taken by Claude, reported to the owner)

- Flow: Google Identity Services button → ID token (`credential`) → `POST /api/auth/google` → our usual session
  (same JWT, sliding 30 min, 12 h cap). Token checked against Google's keys: signature, `iss`, `aud` = our client ID,
  `exp`, `email_verified` true.
- An existing account with the same email is linked on first Google sign-in (Google proves the email). If that account
  had never verified its email, its password is removed and its sessions revoked (tokenVersion + 1): someone who
  pre-registered that email cannot keep access.
- A new Google user is not created silently: the API answers "registration pending" and the app asks for the
  workshop name and the legal acceptance, like the normal sign-up, then creates the workshop with the 14-day trial and
  the user verified, without password.
- Google-only users have no password. They can create one with "Olvidé mi contraseña". Where the app asks the
  password again (export, workshop closure), they confirm with Google instead.
- Employees: an existing active employee can sign in with Google. A pending invitation must still be accepted from
  the email.
- Feature switch `google.auth.enabled` (default true, client ID default above, both overridable by env); disabled →
  the endpoint answers 404 and the app hides the button.

## API contract

`POST /api/auth/google` (public, rate limited like login)
Body: `{ credential: string, nombreTaller?: string, nombreAdmin?: string, telefonoTaller?: string, documentosAceptados?: <same type as register> }`
200: `{ estado: "SESION", token, type: "Bearer", email, emailVerificado: true }`
  or `{ estado: "REGISTRO_PENDIENTE", email, nombreSugerido }` (no account and no `nombreTaller`; nothing is created)
Errors: 401 `GOOGLE_CREDENCIAL_INVALIDA`; 404 when disabled; 403 `INVITACION_PENDIENTE`; plus the same errors as
login (inactive user, closure, `PLAN_FREE_SOLO_TITULAR`, 429) and register (`DOCUMENTOS_LEGALES_DESACTUALIZADOS`,
validation).
Perfil: `usuario.tienePassword: boolean`. Reauthentication endpoints (export, closure) accept `credencialGoogle`
instead of `password`.

## Tasks

- [ ] G1 Backend: V62 (password nullable, `google_sub` unique), token verifier, `/api/auth/google`, linking, pending
  registration, reauth with Google, perfil flag, rate limit, tests. Route: delegated writer.
- [ ] G2 Frontend: GIS loader (SPA only, not the landing), "Continuar con Google" on sign-in and sign-up, pending
  registration step, Google reauth where the password is asked, "Crear contraseña" hint in Cuenta, CSP, tests.
  Route: delegated writer (parallel, other repo, contract above).
- [ ] G3 Legal drafts: mention Google as sign-in provider (what it receives).
- [ ] G4 Parent: full checks both repos, hands-on sign-in on localhost with the owner (only the owner can type the
  Google account), deploy backend first after the owner's yes.

## Progress

(empty)
