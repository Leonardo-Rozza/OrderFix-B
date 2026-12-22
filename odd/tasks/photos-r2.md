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
- [ ] R1 Storage, signature, configuration and tests (inline: one adapter and its test).
- [ ] R2 Operations guide, DEPLOY and legal drafts in both repositories.
- [ ] R3 Local run from the app against a local S3 double that verifies the signature on its own.
- [ ] R4 Owner: bucket, token and Railway variables; then a real photo from a phone.

## Checks
TDD on, runner `./mvnw test`. RDD off in this clone by the owner's choice. Conventional commits without attribution.

## Next step
R1.
