# Keep email attempts inside the shared application budget

## Schema and verification boundaries

V44 adds the two admission tables and narrowly extends current legal schema
consumers, preserving historical V43 fingerprints. Historical recovery profiles
are not repinned: V44 checkpoint/restoration admission remains fail-closed and
unaccredited. Do not infer readiness for those operations from email tests.

Tests use SMTP mocks. The new PostgreSQL tests require an explicit owned local
fixture through `ordenfix.mail.guard.postgres.fixture`; they never read ambient
`DB_URL` or provider configuration. Do not test limits by exhausting a real quota.

V44 is additive, but an older V43 artifact is not automatically compatible with a
V44 database. Do not drop tables or assume a code-only rollback is sufficient;
any real migration, deployment, activation, or rollback requires its own approval.
