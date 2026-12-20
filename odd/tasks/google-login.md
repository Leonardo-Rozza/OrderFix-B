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

- [x] G1 Backend: V62 (password nullable, `google_sub` unique), token verifier, `/api/auth/google`, linking, pending
  registration, reauth with Google, perfil flag, rate limit, tests. Route: delegated writer.
- [ ] G2 Frontend: GIS loader (SPA only, not the landing), "Continuar con Google" on sign-in and sign-up, pending
  registration step, Google reauth where the password is asked, "Crear contraseña" hint in Cuenta, CSP, tests.
  Route: delegated writer (parallel, other repo, contract above).
- [ ] G3 Legal drafts: mention Google as sign-in provider (what it receives).
- [ ] G4 Parent: full checks both repos, hands-on sign-in on localhost with the owner (only the owner can type the
  Google account), deploy backend first after the owner's yes.

## Progress

### G1 Backend (2026-12-20, branch `feat/google-login`, not pushed)

Route: delegated writer, TDD on (JUnit/H2 + Testcontainers PostgreSQL 18.7). Commits, in order:

1. `4bb3674` V62 (password nullable, `google_sub` unique, credential CHECK, erasure trigger) + `User` entity.
2. `95058a8` `jwks-rsa` 0.24.3 + `JwksGoogleTokenVerifier` behind `GoogleTokenVerifier`; `google.auth.*` properties.
3. `d493aa9` `POST /api/auth/google`, linking, pending registration, federated session in `AccountSessionPolicy`.
4. `f88f61f` Reauth with `credencialGoogle` (export, closure, employee access exit), `SIN_PASSWORD`, `usuario.tienePassword`.
5. `624deb4` Rate limit `security.rate-limit.google.*`.
6. `bd7a20e` FRONTEND_INTEGRATION.md and DEPLOY.md.
7. Final fix commit: `deactivate` 2-arg overload kept transactional (self-invocation); PostgresMigrationIT now expects V62.

Decisions beyond the contract:
- Existing account already linked to another Google identity: `409 GOOGLE_CUENTA_YA_VINCULADA` (not 401).
- Failed Google reauth: `400 GOOGLE_CONFIRMACION_INVALIDA`; the Google ID token must be fresh (issued under 5 minutes ago).
- Pending invitation = USER, unverified, with an unused INVITACION token (expired or not).
- V62 trigger `zz_users_liberar_google_sub_v62` clears `google_sub` when the V38 erasure anonymizes a user, so that
  Google account can sign up again. It fires after the V33/V38 guards (trigger name order).
- Password login for a user with no password answers like wrong credentials (principal password coalesced to "").

Checks: see the final report of the writer (unit/H2 `./mvnw test`: 2488 tests; Postgres ITs listed there).
Not verified: a real Google token against Google's live keys (needs the owner's browser; G4).

### Change: access-token flow (2026-12-20, branch `feat/period-range`)

Owner decision: the frontend draws its own "Continuar con Google" button and uses the Google Identity Services OAuth
token client (popup, scopes `openid email profile`), which yields an access token, not an ID token. No client secret.

- `POST /api/auth/google` body field `credential` became `accessToken`; reauth bodies keep `credencialGoogle`
  (its value is now an access token). Responses unchanged.
- `JwksGoogleTokenVerifier` and `com.auth0:jwks-rsa` removed; `GoogleAccessTokenVerifier` (Spring `RestClient`, 3 s
  connect / 5 s read) calls `tokeninfo` (POST form body; `aud` and `azp` = client id, `expires_in` > 0, scopes
  `openid` + email) then `userinfo` (Bearer; same `sub`, `email`, `email_verified` true, `name`).
- `GoogleIdentity.issuedAt` became `expiresAt`; reauth treats a token as fresh when `expiresAt - now >= 3300 s`.
- Any 4xx or failed check: 401 `GOOGLE_CREDENCIAL_INVALIDA`. Unreachable, timeout or 5xx: 503 `GOOGLE_NO_RESPONDE`,
  raised before the login attempt is reserved, so it is not counted.
- Tests: `GoogleAccessTokenVerifierTest` against a JDK `HttpServer` stub; other tests keep the fake verifier.

