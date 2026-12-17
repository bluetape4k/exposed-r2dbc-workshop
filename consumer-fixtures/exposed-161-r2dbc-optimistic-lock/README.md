# Exposed 1.6.1 R2DBC optimistic-lock consumer fixture

English | [한국어](README.ko.md)

This standalone fixture consumes the published `Exposed 1.6.1` R2DBC DSL and
`bluetape4k-exposed-r2dbc:2.2.0-SNAPSHOT` coordinates. It stays outside the
workshop root catalog so a published-coordinate consumer, rather than a
project-substituted build, proves the optimistic-lock contract.

The current published R2DBC artifact still exposes a legacy
`bluetape4k-exposed-dao` bridge that pulls `exposed-jdbc`. The fixture excludes
that edge explicitly and keeps the graph assertion fail-closed until production
issue [bluetape4k-exposed#1022](https://github.com/bluetape4k/bluetape4k-exposed/issues/1022)
removes the leak. This workaround is part of the evidence, not a claim that the
unmodified published graph is already R2DBC-only.

## Covered contract

- `VersionedRecord` and `R2dbcRepository.updateByIdOptimistic(record = ...)`
  update business data and the version in one conditional statement.
- A stale writer receives `OptimisticLockConflictException` with the observed
  version, while a missing ID receives `OptimisticLockMissingRowException`.
- Two independent R2DBC writers can load one version but only one can commit it.
- A conflict rolls back the caller transaction, and a retry succeeds after the
  caller reads the fresh version.
- `CancellationException` from the update callback is propagated unchanged.
- H2 R2DBC is the default contract database. A sequential PostgreSQL contract
  runs only when `R2DBC_POSTGRESQL_URL` names a dedicated database.
- The published graph assertion rejects JDBC/DAO artifacts and verifies that
  the R2DBC H2 driver owns its embedded H2 engine. The assertion runs after the
  #1022 bridge exclusions described above.

The repository helper does not create transactions, retries, or cancellation
wrappers. The caller owns each `suspendTransaction` boundary, rollback, and
fresh-version retry, matching the production API contract.

## Run

```bash
./gradlew -p consumer-fixtures/exposed-161-r2dbc-optimistic-lock cleanTest test \
  assertPublishedGraph --refresh-dependencies \
  --dependency-verification=strict --no-daemon --no-configuration-cache
```

PostgreSQL coverage is explicit and sequential. Without the environment
variable, the test is skipped and the H2 result is not presented as PostgreSQL
evidence:

```bash
R2DBC_POSTGRESQL_URL='r2dbc:postgresql://user:pass@host:5432/database' \
  ./gradlew -p consumer-fixtures/exposed-161-r2dbc-optimistic-lock test \
  --tests 'consumer.R2dbcOptimisticLockConsumerTest.published optimistic repository contract runs sequentially on PostgreSQL' \
  --dependency-verification=strict --no-daemon --no-configuration-cache
```

Run this command against a dedicated PostgreSQL database; the test does not
create or own the server process.

## Provenance

Snapshot artifacts are pinned by Gradle verification metadata. Artifacts without
a Maven Central SHA-256 sidecar are checked by
`scripts/verify_upstream_provenance.py` using the SHA-1 sidecar and a pinned PGP
fingerprint. Do not replace that check with an unverified
`--write-verification-metadata` refresh.
