# Daily copy of the database outside Railway

Status: asked by the owner on 2026-12-29 ("Bajamos una copia diaria nosotros y guardemos en clauflare entonces"). They do not
want Railway's own backups because of the plan. Built on `feat/copia-diaria` from `main`. Publishing, the bucket, the token and
the Railway service need the owner.

## Decisions

- A separate Railway service on a schedule, not a job of the server: it reaches the database by the private network, needs
  `pg_dump` of the same version, and keeps working if the server sleeps or fails. GitHub Actions was discarded because it
  would need the database open to the internet; a Cloudflare Worker cannot run `pg_dump`.
- Encrypted with a public key (`age`): the service cannot open the copies. The private key is only with the owner.
- A copy without workshops does not count. The upload is compared by checksum. Failures go to the log and, optionally, to
  Sentry, which also notices a copy that never arrives.
- 30 days kept by the bucket, 7 of them locked against deletion, also with the service's own token.
- No `railway.json`: Railway stops reading it on 2027-01-01, so the schedule is set on its screen.

## Tasks

- [x] D1 Copy, restore check and test with invented data
- [x] D2 Guide `docs/operations/copia-diaria.md`
- [ ] D3 Publish, with the owner's yes
- [ ] D4 Owner: key, bucket, token, service, first copy
- [ ] D5 Restore the first real copy with `probar-copia.sh`
- [ ] D6 Exact steps to go back to a copy in Railway, tried on a new database

## Evidence

- 2026-12-29: `ops/copia-diaria/prueba.sh`, 12 checks, all good in 13 s: PostgreSQL 18.7 with the real schema (V1 to V73),
  2 workshops and 500 customers copied, encrypted, uploaded to a storage double, opened and restored; wrong key, cut file,
  rejected upload, wrong password, empty database and missing variable all fail as they should. R2 and Railway themselves are
  untried.
