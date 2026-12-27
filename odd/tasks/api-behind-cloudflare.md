# The API behind Cloudflare

Status: live since 2026-12-27 (`053530e`, CI green); `EDGE_REQUIRED` pending until Vercel is off. Asked by the owner on 2026-12-27 ("sigamos con lo de Cloudflare"). It is C4 of
`odd/tasks/cloudflare-hosting.md` in the web repository. Publishing needs its own yes.

## Objective
Requests to the API go through Cloudflare, and nobody can skip it by calling the Railway address.

## Why
Today the browser calls Railway directly, so Cloudflare protects the page but not the data. Moving only the address is not enough:
- The Railway address would stay open beside it.
- The limits of sign-in attempts use the visitor's address. Railway does not document what it does with `X-Forwarded-For` behind another
  proxy. If the server saw Cloudflare's address, all the workshops would share ten sign-ins a minute.

## Decisions
- Cloudflare adds a secret header (`X-OrdenFix-Edge`, a request header transform rule, free plan). Cloudflare's address ranges prove nothing by
  themselves: any Cloudflare customer can reach Railway from them.
- Only with that secret the server believes `CF-Connecting-IP`. Without it everything works as before.
- Two switches, so the change has no cut: `EDGE_SHARED_SECRET` recognizes Cloudflare; `EDGE_REQUIRED=true`, last, refuses the rest except
  `/actuator/health`, which Railway calls by itself.
- The answer carries `X-Edge-Verified: true` when the secret matched. It lets anyone check the setup without seeing the secret.
- IPv6 visitors count by their /64 network in the limits, because one home or server owns all of it. The consent evidence keeps the full address.
- Bot Fight Mode stays off: it cannot be skipped for one path and would stop the Mercado Pago notifications.

## TDD
On (project configuration). Runner: `./mvnw … test -Dtest=…`, closing with `clean verify`.

## Tasks
- [x] T1 Server: recognize Cloudflare, its visitor address and the optional refusal of direct calls. RED observed as a compilation error, then green.
- [x] T2 Server: limits by /64 for IPv6. Needed now: Railway has no IPv6 address and Cloudflare does. The tests were written with the code, no RED observed.
- [x] T3 Guide for the owner (`docs/operations/api-detras-de-cloudflare.md`), variables in `DEPLOY.md`.
- [x] T4 Full suite: 2944 unit, 992 integration (10 skipped, as before) including 39 heavy, 0 failures. Real run of the jar with the check on: direct
  calls and a wrong secret 403, health 200, preflight and API 200 with the secret, the eleventh sign-in of one visitor 429 while another goes on.
  Not tried yet against the real Cloudflare and Railway.
- [x] T5 Published with the owner's yes. Domain, DNS, rules, secret, proxy and `VITE_API_BASE_URL` set by the owner. Checked from outside: secret
  recognized, CORS, nothing cached, a forged `CF-Connecting-IP` gets 403 from Cloudflare, IPv4 and IPv6 visitors count apart. The live web
  calls `https://api.orden-fix.com.ar`. On the Railway address the count jumps between requests, which suggests it groups visitors by proxy.
- [ ] T6 Owner: sign in with password and Google, save a photo.
- [ ] T7 From 2026-12-30, with Vercel off: `EDGE_REQUIRED=true` and check that the Railway address answers 403.
- `EDGE_REQUIRED` waits until Vercel is off (from 2026-12-30): its copy of the web still calls the Railway address.
