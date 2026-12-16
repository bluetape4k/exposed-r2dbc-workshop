# Exposed 1.6.1 R2DBC DAO advanced consumer fixture

English | [한국어](README.ko.md)

This standalone fixture consumes the published `Exposed 1.6.1` R2DBC DAO and
`bluetape4k-exposed-r2dbc-dao:2.2.0-SNAPSHOT` coordinates. It is intentionally
separate from the workshop root catalog so the published graph, opt-in boundary,
and JDBC DAO exclusion are tested without project dependency substitution.

## Covered contract

- `newSuspend`, relation `Flow` materialization, and `attach()` inside a
  caller-owned `ExposedR2dbcDaoSupport.withTransaction` block.
- `findByIds` / `forIds` with empty, missing, and duplicate IDs.
- `findByIdAndUpdate` and `findSingleByAndUpdate`, including missing and
  non-unique predicates.
- `reload(entity, flush = true)` and the change-tracking flush boundary.
- Flow cancellation, rollback of a tentative child, and reuse of a caller-owned
  pool with one connection.
- A sequential PostgreSQL contract test, enabled only when
  `R2DBC_POSTGRESQL_URL` points to a dedicated database.
- Published graph assertion, JDBC DAO exclusion, and the expected
  `ExperimentalR2dbcDaoApi` no-opt-in compile failure.

Entity and relation `Flow` values are consumed before the transaction closes.
The fixture does not create or close the application's `R2dbcDatabase` or pool
until the test owns their cleanup. Candidate 5 ID strategy wrappers remain an
independent example and are not folded into this fixture's contract.

## Run

```bash
./gradlew -p consumer-fixtures/exposed-161-r2dbc-dao cleanTest test \
  assertPublishedGraph --refresh-dependencies \
  --dependency-verification=strict --no-daemon --no-configuration-cache

./gradlew -p consumer-fixtures/exposed-161-r2dbc-dao compileNoOptInKotlin \
  --refresh-dependencies --dependency-verification=strict \
  --no-daemon --no-configuration-cache
```

The second command is expected to fail and must report
`ExperimentalR2dbcDaoApi`. It is a controlled negative compile, not a broken
consumer build.

The fixture defaults to H2 R2DBC. PostgreSQL contract coverage belongs to the
sequential lane and is enabled explicitly so a missing PostgreSQL environment
is recorded as a skip rather than presented as a passing H2 result:

```bash
R2DBC_POSTGRESQL_URL='r2dbc:postgresql://user:pass@host:5432/database' \\
  ./gradlew -p consumer-fixtures/exposed-161-r2dbc-dao test \\
  --tests 'consumer.Exposed161R2dbcDaoConsumerTest.published R2DBC DAO contract runs sequentially on PostgreSQL' \\
  --dependency-verification=strict --no-daemon --no-configuration-cache
```

Run this command sequentially against a dedicated PostgreSQL database; the
test does not create or own the server process.

## Provenance

Snapshot artifacts are pinned by Gradle verification metadata. Artifacts without
a Maven Central SHA-256 sidecar are checked by
`scripts/verify_upstream_provenance.py` using the SHA-1 sidecar and a pinned PGP
fingerprint. Do not replace that check with an unverified `--write-verification-
metadata` refresh.
