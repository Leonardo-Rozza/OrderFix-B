# Keep email attempts inside the shared application budget

All three HTTPS paths use database admission: account verification/password reset,
repair-ready messages, and closure/restoration notices. This feature does not
activate mail, contact a provider, expose metrics, or change health readiness.

## Configuration

| Environment variable | Default | Meaning |
| --- | --- | --- |
| `EMAIL_DAILY_ATTEMPT_LIMIT` | `80` | Shared reservations per UTC calendar day |
| `EMAIL_RECIPIENT_COOLDOWN_SECONDS` | `60` | Minimum interval for the same normalized recipient, across message types |
| `MAIL_ENABLED` | `false` | Existing mail switch; changing limits does not enable it |
| `API_KEY_RESEND` | absent | HTTPS send credential; legacy `MAIL_PASSWORD` is not a fallback |

Repair and closure opt-ins remain independent and default off. No `spring.mail.*`
settings or SMTP sender are configured by the public application properties. See
[email operations](email.md) before activation; health is not a provider delivery check.

Limits must be positive integers and consistent across application replicas.
The recipient key is SHA-256 of the trimmed, lowercased address. It is pseudonymous,
not anonymous; restrict database access. No recipient address or message is stored
in the admission tables. The database UTC clock determines the reservation day.

## What is counted

A durable reservation is made before token replacement or the provider request.
Reservations survive application restarts and are shared by instances using the same database.
A single-use, recipient-bound permit prevents charging the physical attempt twice.
HTTPS runs after the reservation and token transactions have completed, without
holding their database locks. Lock/statement/transaction waits are bounded; pool
exhaustion or an uncertain reservation commit fails closed instead of sending.

A reservation is not a delivered email. Failed, ambiguous, or abandoned admitted
attempts are not refunded. Messages sent by other applications or provider tools
are outside this budget, so this is not proof of remaining provider quota.

## Failure behavior

- Daily-limit, cooldown, or admission failure leaves the previous account token
  unchanged. Password-reset/re-send HTTP replies remain generic to avoid account
  enumeration. Requests within the cooldown can succeed publicly without sending.
- A caller rollback or unconfirmed caller commit cannot trigger reset admission,
  token replacement, or HTTPS delivery. Normal requests use an independent token
  transaction.
- A later HTTPS failure can still invalidate the preceding account link under the
  existing replacement policy. Multiple simultaneously valid links are not added.
- Repair admission denial is a pre-send failure; closure denial is retryable.
  Existing repair backoff and maximum 10 attempts are unchanged. An exception
  during the HTTPS request remains uncertain and is never automatically treated as
  safe to resend.
- A provider rejection, including quota rejection, does not turn global health DOWN.
  A healthy application or a generic HTTP success does not prove inbox delivery.

## Local diagnostics

Internal Micrometer counters are `ordenfix.email.admission` (channel/reason) and
`ordenfix.email.delivery` (channel/outcome). Labels come only from bounded enums;
never add email addresses, tokens, subjects, message bodies, or provider responses.
Logs report sanitized outcome codes. Registry failures do not change delivery
results. No public metrics endpoint or remote alert is enabled by this feature.

## Schema and verification boundaries

V44 adds the two admission tables and narrowly extends current legal schema
consumers, preserving historical V43 fingerprints. Historical recovery profiles
are not repinned: V44 checkpoint/restoration admission remains fail-closed and
unaccredited. Do not infer readiness for those operations from email tests.

Tests use the shared HTTPS client with mocks or an owned loopback HTTP server,
never a real provider. The new PostgreSQL tests require an explicit owned local
fixture through `ordenfix.mail.guard.postgres.fixture`; they never read ambient
`DB_URL` or provider configuration. Do not test limits by exhausting a real quota.

V44 is additive, but an older V43 artifact is not automatically compatible with a
V44 database. Do not drop tables or assume a code-only rollback is sufficient;
any real migration, deployment, activation, or rollback requires its own approval.
