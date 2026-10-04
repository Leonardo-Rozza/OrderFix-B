# Current canonical Docker image verification

The unchanged backend Dockerfile built successfully and its immutable image passed an isolated synthetic PostgreSQL smoke. This verifies the local image, not deployed services, real email/payment/photo providers, or overall production readiness.

## Candidate and authorization

- Backend HEAD: `cb82a0bb9e714e9c1142651de6e3a1753144b35a`; behavior candidate `364a90a`.
- Fresh proof: `/private/tmp/ordenfix-docker-central.mhl8gcf8`; exact public snapshot: 1,290 files, original/copy SHA256 equality.
- Dockerfile SHA256: `d53ddc03f2acf830bf59d14627883eb77b707845cbdf6c5a5931e6fb8951e32c`; POM and ignore unchanged.
- Explicit local Docker socket and fresh synthetic HOME/empty client config. No ambient Maven/Docker credentials, registry pulls, source uploads, deployment, cache seeding, host-JAR substitution, or original source/Git edits.
- User-authorized downloads: anonymous public artifacts only from `https://repo.maven.apache.org/maven2`.
- TDD remains ON from the existing project decision; this is verification of unchanged production code, so a new production RED/GREEN is N/A. The previously passing 10,605 canonical cases and 22 real-browser cases were not rerun or counted as image checks.

## D1: exact canonical build

Offline public-builder preflight confirmed Maven 3.9.11/Java 21's sole default artifact/plugin URL is Central `/maven2`, with no active servers, auth, proxies, profiles, user settings or executable extensions. The three standard extension README placeholders are not executable extensions.

A newly reconstructed temporary helper implements the previously approved relay design; the old helper was unavailable and was not recovered. Its listener binds only the owned internal address and forwards opaque TLS only to fixed `repo.maven.apache.org:443`. Before upstream enablement, the internal client resolved Central to the owned relay; the disabled listener closed without upstream, and off-network documentation-address connections failed. TLS is not decrypted: host/port restriction and separate Maven path/auth configuration evidence are distinct checks.

Recorded command, from `<proof>/source`:

```sh
/Volumes/DiscoExtern/Docker.app/Contents/Resources/bin/docker build --pull=false --network=36cdb36acf184604e8897d9abb0ea76c800cdf4b3fd2a7e3766fd86b749c5744 --add-host=repo.maven.apache.org:172.20.0.2 --tag ordenfix-docker-current:mhl8gcf8 --iidfile /private/tmp/ordenfix-docker-central.mhl8gcf8/build/image-id .
```

Environment: synthetic HOME and DOCKER_CONFIG under proof, PATH `/usr/bin:/bin`, DOCKER_HOST `unix:///Users/leonardorozza/.docker/run/docker.sock`, DOCKER_BUILDKIT `0`. Legacy builder reused cached canonical Maven and Temurin bases without registry metadata lookup.

- Build: exit **0**, **91.01 seconds**; all 14 Dockerfile steps completed, including the canonical three-JAR private-configuration gate and required V38 check.
- Image: `sha256:60c5265c1a50aa20e7999bfd7d02c9576deb667e4cc1a0b803c42fce66f51c1d`.
- Build log SHA256: `84f7e2d1e1617354aa6ba45764d246a01134608de01ac3e427de953eafe7ebf6`.
- Relay: six enabled fixed-Central TLS connections, zero relay errors; disabled again after the build. No HTTP path/header inspection is claimed.

## D2: immutable-image inspection and isolated runtime

The final image and canonical build-stage JARs were extracted through owned, never-started artifact holders. Main, legal CLI, recovery CLI, and runtime main JAR inspections found no private/local/dev/prod configuration. Each contains required V38 and all 41 migration files matching current source hashes, plus the exact public application.properties. Runtime main JAR matches the builder-produced main JAR, SHA256 `301be54239edeca46f1e6b81de521980b8d6b2ccf519c95a71ab74494a4fb876`.

Fresh owned PostgreSQL and this exact image ran on an internal network with **no published ports**. A cached Maven-base helper issued actual HTTP requests to the owned app; redirects were disabled, and off-network documentation-address probes failed. Synthetic settings explicitly use JPA `validate`, Flyway enabled, classpath-only configuration/imports empty, synthetic admin/JWT/encryption material, and all 27 known opt-in/provider/effect flags OFF.

| Check | Observed result |
| --- | --- |
| PostgreSQL | 16.14; 41 successful Flyway migrations, latest 41 |
| Startup | JPA EntityManagerFactory initialized under explicit `validate`; application started |
| Identity | `appuser`, UID 999; image USER and runtime identity non-root |
| Heap | canonical 75% entrypoint; measured 402,653,184-byte heap under 536,870,912-byte container limit |
| Health | `/actuator/health`, readiness and liveness: HTTP 200, status UP |
| Image/runtime | immutable iid used; no OOM; command/config and artifact hashes verified |

**Scheduler limitation:** 27 flags OFF does not disable all schedulers. `src/main/java/com/leonardorozza/mvgrreparacionesbackend/service/impl/SuscripcionScheduler.java:21–43` remains unconditional at 03:00; repository predicate is `EstadoSuscripcion.TRIAL` and `fechaFinTrial < today` (`persistence/repository/SuscripcionRepository.java:28`). At `2026-10-04T11:45:41.504376+00:00`, the isolated owned DB query found zero TRIAL/eligible expired TRIAL rows and one PRO/ACTIVA bootstrap subscription. No scheduler behavior was changed and this observation is not proof of universal scheduler shutdown.

## Retained failures and preservation

- Prior offline build remains frozen in `/private/tmp/ordenfix-docker-current.rw1d0dwp`: missing Spring Boot 4.0.6 parent under network=none, exit 1. It is not relabeled successful.
- Initial temporary preflight rejected standard README-only extension directories; setup then attempted an IP read from an unstarted container. Both failed attempts and helper versions are retained separately. An optional public-layout diagnostic lacked the `file` utility (exit 127); subsequent filenames/text classification succeeded without installing anything.
- First D2 helper expected concatenated PostgreSQL boolean `t`, but received `true`; actual image was healthy. Failed helper/SQL evidence is retained in `attempts/d2-01`. Structured JSON SQL and fresh HTTP/user/heap checks then passed on the same immutable image/runtime, without resetting the DB or changing source.
- All **39 preexisting tagged/intermediate image IDs** preserved; **48 image IDs** remain, including all nine new build layers/final image. No image removal, cache removal or prune.
- All **eight preexisting containers**, their selected configurations/restart policies/runtime identities, and preexisting network IDs preserved, including prior failed builder `a582426d1d2c`.
- Cleanup removed only captured, ownership-checked new helper/artifact/probe/app/PG/relay containers and three owned networks. The build image and intermediates remain.
- Six unrelated dirty-file hashes and all 1,290 original/snapshot public-file hashes match. Backend HEAD/dirty status unchanged; existing PID11272/backend52184 remains UP and its running JAR hash is unchanged. Its target directory was not cleaned or replaced.

## Evidence and next boundary

`build/command.json`, `build/result.json`, `build/build.log`, `build/image-id`, `preflight-result.json`, relay logs, `runtime/artifact-guards.json`, `runtime/result.json`, `runtime/scheduler-safety.json`, HTTP/raw startup/database logs, `cleanup-result.json`, and the frozen proof manifest retain commands, exits, ownership and hashes. Resource identifiers above are historical and were cleaned; do not replay the scripts against those expired identifiers.

Parent independently validates proof and controls transfer, task closure, work-unit commits and native RDD disposition. The prior C1 review consent is not consent for this new candidate. No provider/native review ran here. Railway/Vercel configuration, real SMTP/Cloudinary/MercadoPago checks and deployed verification remain separate pending work.
