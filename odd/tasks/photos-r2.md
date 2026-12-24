# Private photos on Cloudflare R2

## Objective
Store the private repair photos in Cloudflare R2 instead of Cloudinary, before photos are enabled in production.

## Why
R2 costs far less and the app uses no image transformation. Photos were never enabled in production, so nothing has to be migrated.

## Scope
- One `PrivatePhotoStorage` implementation over the R2 S3 API; the Cloudinary one, its configuration and its live test go away.
- Configuration, operations guide and legal drafts name R2.
- Out of scope: the owner's account and bucket, legacy photo URLs, the browser lab that could point at Cloudinary (frontend `e2e-photos-real`).

## Design
- No SDK: the calls are PUT, HEAD, GET and DELETE of one object, signed with AWS Signature V4 (region `auto`).
- Fixed endpoint `https://<account>.r2.cloudflarestorage.com`; nothing in a request can change it. No redirects.
- Upload sends `If-None-Match: *`, which R2 evaluates atomically, so a retry can never replace a photo. A 412 returns the stored object; the service then reads it back and checks its SHA-256.
- Each upload stores its own random identity and time as object metadata. They fill `asset_id` and `asset_version`, whose format the V35 receipts restrict.
- An object counts as absent only when R2 answers `NoSuchKey`. HEAD has no body, so a 404 is confirmed with GET: a missing bucket must not look like a deleted photo.
- R2 has no conditional delete. Keys are random and never overwritten, so identity is checked before and absence after.

## Tasks
- [x] R1 Storage, signature, configuration and tests (inline: one adapter and its test). Commit `ce3b433`. Red first: 40 of 78 tests failed against a stub, then all passed.
- [x] R2 Operations guide, DEPLOY and legal drafts in both repositories (web `1917a26`).
- [x] R3 Local run from the app against a local S3 double that verifies the signature on its own, 2026-12-22.
  - The double accepted curl's own signature and refused a wrong secret and an anonymous request.
  - Through the API: upload, read of the same bytes, anonymous read refused, delete, storage down during read, upload and delete, and an answer lost after storing (the retry recovered the photo, with no second copy).
  - Phone-sized browser: add and open a photo.
  - Not verified: real R2.
- [ ] R4 Owner: bucket, token and Railway variables; then a real photo from a phone.
  - 2026-12-23: bucket, token and variables set, backend healthy. The owner saved a real photo from an iPhone in production and opened it from the repair (screenshot, "Guardada el 23 de dic de 2026, 23:03"). Deleting a saved photo is still unconfirmed; the owner tests that and several photos after the move to Cloudflare.

## Checks
Full `./mvnw test`, 2026-12-22: 2571 tests, 0 failures, 0 errors, 0 skipped.

TDD on, runner `./mvnw test`. RDD off in this clone by the owner's choice. Conventional commits without attribution.

## Notes
- R2 Standard storage goes from 0.015 to 0.0185 USD/GB-month for subscriptions from 2027-01-01; earlier ones keep the old rate until 2027-03-15. The first 10 GB stay free.
- The frontend runner `scripts/run-photos-real.mjs` still offers a Cloudinary mode, but it was already unusable: `PrivatePhotoBrowserE2E` was removed in `7ee475a`.

## Next step
R4: the owner confirms deleting a saved photo.
