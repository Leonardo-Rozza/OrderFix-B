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
- [x] B1 `fotosHabilitadas` in the profile (delegated writer). Commit `a94c8d6`.
  - RED: test compilation failed (`PerfilService` had no photo provider and the response no `fotosHabilitadas`).
  - GREEN: `./mvnw test -Dtest='PerfilClosureAccessTests,PerfilTests,JwtRestrictedAccessTest,WorkshopClosureHttpIT,WorkshopClosureAccountHttpIT'`: 94 tests, 0 failures, 0 errors.
- [x] B2 Delivery photos on a delivered repair (delegated writer). Commit `bed3928`. Also applies to upload and finalize, without which a creation cannot complete.
  - RED: `./mvnw test -Dtest=PrivatePhotoServiceImplIT`: 51 tests, 1 error (`aDeliveredOrderStillAcceptsAddingAndRemovingDeliveryPhotos`, refused with the closed-order message).
  - GREEN: same command: 51 tests, 0 failures, 0 errors.
- [x] B3 Full `./mvnw test` (2522 passed) and a local run with the web, 2026-12-21. The profile flag, a delivery photo on a delivered repair and the refusal text were seen working from the app.

## Constraints
TDD on (runner `./mvnw test`, PostgreSQL ITs). Conventional commits without attribution. Delivery strategy: ask-on-risk, one push together with the web, backend first.
Web side: `odd/tasks/repair-photos-section.md` in the frontend repository.

## Next step
Publish with the web after the owner approves.
