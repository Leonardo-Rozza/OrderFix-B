# Module review: Usuarios y empleados

## Objective

Make employee management, sign-in identity and the personal account correct, safe and self-explanatory:
one email is one account whatever its capitalization, no request answers 500 for a valid-looking input,
deactivating someone really ends their sessions, and the ADMIN can fix a mistake without support.

Branches: `review/usuarios` in both repos, cut from `main` (backend f53a404, frontend 241bbef).
Engram mirror `odd/usuarios/tasks`: pending (Engram tools unavailable in the 2026-12-18 session).

## Module map (two delegated read-only mappers, 2026-12-18)

Backend (`src/main/java/.../mvgrreparacionesbackend`):
- Roles are only `ADMIN` (the titular, one per workshop, V26 partial unique index) and `USER` (employee).
  "Técnico" is any user set in `reparaciones.tecnico_id`; only the ADMIN assigns (`ReparacionCampos:47`).
- `User`: `email` globally unique (V1, case-sensitive), `username` ≤ 50 not unique, `active`,
  `emailVerificado`, `tokenVersion`, `taller`. No audit fields, no phone.
- `UsuarioController` (`/api/usuarios`, ADMIN only): POST create (ADMIN sets the initial password, role
  forced to USER, verification email sent after commit), GET list (no paging), GET one, PATCH
  `{active}` (role immutable, cannot deactivate yourself). No delete, no edit of name or email.
- `GET /api/perfil` (any role), `POST /api/cuenta/baja-acceso` (USER leaves the workshop, bumps
  `tokenVersion`). Passwords change only through "olvidé mi contraseña" by email.
- Employees must verify their email before operating (`JwtFilter:81-90`).
- FREE: only the titular (402 `EMPLEADOS_PLAN_FREE` on create; 403 `PLAN_FREE_SOLO_TITULAR` at sign-in).
  PRO: no employee limit.

Frontend (`src/`): `UsuariosPage.tsx` (list, status pill toggles active, plan notice),
`UsuarioFormModal.tsx` (name, email, password ≥ 6), `AccountPage.tsx` (read-only account data),
`AccountMenu.tsx`, `AccountAccessExitPage.tsx` (employee leaves), `LoginPage.tsx` (titular-only notice).
Roles in the frontend: `'ADMIN' | 'USER'`; "Empleados" nav is `adminOnly`.

## Findings

Confirmed in code (RED tests will prove the behavior):
- U1 Emails are not normalized anywhere in the backend (create, register, login, reset, verification
  resend; `UsuarioRepository` `existsByEmail`/`findByEmail` exact; V1 `UNIQUE` is case-sensitive).
  `Juan@x.com` and `juan@x.com` can be two accounts, and signing in with a different capitalization
  fails.
- U2 Passwords longer than 72 bytes answer 500. Spring Security 7.0.5 `BCrypt` throws
  `IllegalArgumentException("password cannot be more than 72 bytes")`, and the DTOs allow 100
  characters (`CrearUsuarioRequestDTO:26`, `RegisterRequestDto:21`, `ResetPasswordRequestDto:8`);
  the generic handler answers 500.
- U3 Deactivation by the ADMIN does not bump `tokenVersion` (`UsuarioService:106-108`), unlike
  baja-acceso. The block is immediate while inactive, but if the ADMIN reactivates within 30 minutes the
  old token works again.
- U4 "Ya existe una cuenta con ese email." (`UsuarioService:49`) tells any ADMIN that an email is
  registered in another workshop.
- U5 A mistake cannot be fixed: name and email are not editable and there is no delete. A wrong email
  keeps the address taken, the employee can never verify, and the ADMIN cannot resend the verification
  from the app.
- U6 No password change while signed in, for anyone. The ADMIN knows the employee's initial password and
  has no way to reset it.
- U7 Stale comment `User.java:40` ("verificación suave") contradicts the hard block in `JwtFilter`.
- U8 To verify: `WorkshopClosureReauthenticationService:192` and `ExportReauthenticationService:199` look
  up by email; check they reject an old `tokenVersion`.
- Accepted: employees can read datos-cobro and the QR (`RolTests:178`, on purpose). No audit of who
  deactivated whom (low, not in this review).

Frontend:
- UF1 Tapping the status pill deactivates an employee at once, with no confirmation
  (`UsuariosPage.tsx:117`).
- UF2 Your own pill is disabled with only a `title` (no `BotonConMotivo`), invisible on touch and to
  screen readers.
- UF3 The pill shows the state ("Activo") but acts as the action, without an accessible name; the toast
  says "Empleado actualizado" for both directions.
- UF4 `isPending` is shared: every pill locks while one row saves, without showing which.
- UF5 Create errors have no code mapping; the raw server message is shown.
- UF6 The same role has four names: "Administrador titular", "Titular del taller", "Administrador",
  "Empleado". The form field "Usuario" is really the person's name.
- UF7 "(vos)" compares emails, not ids (`UsuariosPage.tsx:78`).
- UF8 "Verificación de email no disponible" is unclear; there is no resend action for the ADMIN.
- UF9 `AccountPage` is read-only: no name edit, no password change (ties to U6).
- UF10 Password rules: min 6, max 100 in the forms; must match U2 (max 72 bytes).
- Accepted: no route-level role guard; `/usuarios` shows "Solo para administradores" to employees.

## Decisions

(Asked one at a time.)

## Tasks

- [x] T0 Map both repos (two delegated read-only mappers) and confirm U1–U3 in code.
- [ ] T1 Owner decisions.
- [ ] T2 Backend (TDD).
- [ ] T3 Frontend (TDD).
- [ ] T4 Full checks, e2e, review, deploy with the owner's go-ahead.
