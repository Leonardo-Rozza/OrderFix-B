# Move the web from npm to pnpm

Status: agreed with the owner on 2026-12-27, to start from 2026-12-30, once Vercel is off (one hosting to change instead of two).

## Why
Supply-chain protection, not speed: all managers download from the same registry, but pnpm waits before accepting a new version and
runs no install script that was not allowed. Installing takes 9 s of a CI run whose tests take 195 s and browser tests 503 s.
Bun was discarded: its built-in list of trusted packages includes two that were attacked.

## Tasks
- [ ] N1 Exact `packageManager`, lockfile imported from `package-lock.json` without changing versions, build scripts allowed one by one
      (today: `@swc/core`, `esbuild`, `fsevents`, `msw`), minimum age on. Read the notes of the chosen major first
- [ ] N2 CI, `scripts/e2e-docker.sh`, Playwright configs, release guard test, `JourneysBrowserE2E`, Dependabot support, docs
- [ ] N3 Preview build on Cloudflare with the same version, then publish with the owner's yes
