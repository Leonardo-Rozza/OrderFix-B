# Security lab over the whole application

Status: in progress, asked by the owner on 2026-12-27 ("con todo lo que sería Mercado Pago integrado... al 100% de la aplicación").

## Objective
One ARTEX run that covers API and web with payments, email, Google sign-in, photos and account closing on, instead of a first
run with all of them off and a second one for payments.

## Why simulated providers
- Attacking Mercado Pago is not allowed, and its keys must not sit on the machine under attack.
- The application runs unchanged: its provider addresses are fixed, so Docker resolves those names to `providers/` and the JVM
  trusts only the certificate made for the copy.
- Accepted limit: the simulator behaves as seen in the trial with test accounts (`mercado-pago-pulido.md`); it does not prove
  the real integration, HTTPS, Cloudflare nor Railway.

## Constraints
- Only `ops/security-lab/` and documents change. Nothing runs on the owner's Mac except the lab without ARTEX.
- Renting the machine, loading keys and starting the run are the owner's steps.

## Tasks
- [x] S1 Simulator of Mercado Pago, Resend, Google and R2, with its tests (`node --test ops/security-lab/providers/`).
- [x] S2 Web served as in Cloudflare (`_headers` and the real Worker), without the HTTPS-only rules.
- [x] S3 Compose, keys, network and isolation check. Fixes the seed, which failed since V72 because registering demands the
  accepted documents.
- [x] S4 Data: Norte pays through the simulator, a photo in each workshop. Brief with payments, closing, Google and web.
- [x] S5 Local trial on the Mac without ARTEX: the four services up, seed and check.
- [ ] S6 Owner: publish both branches, then the rented machine. `network.sh` and `setup.sh` never ran on Linux.

## Evidence
- S1: red with the module missing, then 8 of 8.
- S2: opened in a browser, the first build refused an API without HTTPS, and without HTTPS a browser hides `crypto.randomUUID` and
  `crypto.subtle`. Both solved only in the lab (`web/insecure-context.js`, red then 2 of 2). Signed in from an insecure context:
  dashboard, account and repair with no console errors.
- S5 on the Mac, API image assembled from the packaged jar: seed complete; another workshop's photo 404; forged notice 401;
  rejected card leaves no PRO; two charges, refund of the first keeps PRO and of the last ends it and cancels the renewal; Google
  asks to complete the registration; recovery, PRO and closing emails arrive; a closed workshop answers 403.
- `check.sh` on the Mac: names, certificate and keys pass. The firewall lines and the tester's access fail there, as expected:
  they need `network.sh`, which is Linux only.

## Next step
S6. From 2026-12-30 the web moves to pnpm: `web/Dockerfile` uses `npm ci` and must change with it.
