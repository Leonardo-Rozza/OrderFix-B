# Repair photos section: backend support

## Objective
Give the web what the "Fotos del equipo" section needs: whether photos are enabled, and delivery photos after the repair is delivered.

## Problem and why
The owner wants every repair to show how the device arrived and how it left. Today the web cannot tell that photos are off, so the form offers a field that fails after saving; and a delivered repair refuses the delivery photo, which is exactly when it is taken.

## Contract
- `GET /api/perfil` adds `fotosHabilitadas: boolean`: true only when the private photo service exists.
- `ENTREGADO` repair: `POST_REPARACION` photos can be added and deleted; `INGRESO` photos cannot.
- `CANCELADO` and `ABANDONADO`: no photo changes. Open repairs: unchanged.
- Reading is always allowed, as today. No migration.

## Tasks
- [ ] B1 `fotosHabilitadas` in the profile (delegated writer).
- [ ] B2 Delivery photos on a delivered repair (delegated writer).
- [ ] B3 Full `./mvnw test` and a local run with the web.

## Constraints
TDD on (runner `./mvnw test`, PostgreSQL ITs). Conventional commits without attribution. Delivery strategy: ask-on-risk, one push together with the web, backend first.
Web side: `odd/tasks/repair-photos-section.md` in the frontend repository.

## Next step
B1.
