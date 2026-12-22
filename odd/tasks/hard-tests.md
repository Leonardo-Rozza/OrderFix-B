# Hard tests before launch

## Objective
Try to break the application on purpose, locally, and fix what breaks before the public launch.

## Scope
- Local only: own database copy `ordenfix_hard`, synthetic accounts, email and payments off.
- Out of scope: load or attacks against production, which need the owner's explicit approval.

## Tasks
- [ ] H1 Isolation: another workshop, an employee and an anonymous visitor against every endpoint; forged and altered tokens.
- [ ] H2 Malformed data: wrong types, extreme sizes and numbers, control characters, paging and sorting. Nothing may answer 500.
- [ ] H3 Races: the same action many times at once (charges, stock, quotes, deliveries, registration).
- [ ] H4 Many users at once: response times and errors under sustained load, and recovery afterwards.
- [ ] H5 Fix the confirmed findings, each with a test that fails first.

## Route
Inline: scripts against a running application. Fixes are routed one by one.

## Checks
TDD on for fixes, runner `./mvnw test`. RDD off in this clone by the owner's choice.

## Findings
None yet.

## Next step
H1.
