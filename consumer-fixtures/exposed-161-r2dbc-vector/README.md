# Exposed 1.6.1 R2DBC MySQL Vector consumer fixture

English | [한국어](README.ko.md)

This standalone fixture shows how an R2DBC application stores and reads fixed-size
embeddings in MySQL 9+ with the published
`bluetape4k-exposed-mysql8:2.2.0-SNAPSHOT` adapter and Exposed `1.6.1`.
It stays outside the workshop root build so the example proves a
published-coordinate consumer boundary.

## Covered contract

- `Table.mysqlVector(name, dimensions)` registers a native
  `VECTOR(dimensions)` column without opening a transaction.
- `suspendTransaction` writes fixed-size and nullable `FloatArray` values and
  materializes the result Flow before the transaction closes.
- The asyncer R2DBC MySQL driver currently exposes native `VECTOR` results as an
  `UNKNOWN` codec, so readback uses MySQL's `VECTOR_TO_STRING` projection and
  parses the server-supported text form explicitly; writes still use the native
  published VECTOR column type.
- Cancellation rolls back the in-flight write and leaves the caller's
  `R2dbcDatabase` reusable.
- The generated DDL and `DISTANCE(..., 'COSINE')` expression are checked through
  Exposed's published SQL builder.
- A value with the wrong dimension fails before R2DBC execution.
- The published graph contains Exposed `1.6.1` R2DBC, the MySQL R2DBC driver,
  and the MySQL adapter, while rejecting JDBC, DAO, Oracle, MariaDB, and
  PostgreSQL artifacts.

The production API and its capability guard are implemented in
[bluetape4k-exposed#1007](https://github.com/bluetape4k/bluetape4k-exposed/issues/1007).
This consumer fixture is the R2DBC example for
[exposed-r2dbc-workshop#250](https://github.com/bluetape4k/exposed-r2dbc-workshop/issues/250).
Oracle and `pgvector` are deliberately outside the supported scope.

## Run

The default test is Docker-free and verifies lazy registration and the
unsupported-context guard:

```bash
./gradlew -p consumer-fixtures/exposed-161-r2dbc-vector test \
  --dependency-verification=strict --no-daemon --no-configuration-cache
```

Run the sequential MySQL 9 integration lane explicitly. The container image is
`mysql:9.0` by default and can be replaced with `MYSQL_VECTOR_IMAGE`:

```bash
MYSQL_VECTOR_RUN=true \
  ./gradlew -p consumer-fixtures/exposed-161-r2dbc-vector cleanTest test \
  --dependency-verification=strict --no-daemon --no-configuration-cache
```

The test collects every Flow inside the transaction and closes the registered
database before the container stops. It does not print credentials or connection
URLs. A remote HeatWave endpoint is not required for the deterministic
SQL-generation check; capability-specific live queries are intentionally
disabled unless a separately secured test environment supplies them.

## Graph and provenance checks

```bash
./gradlew -p consumer-fixtures/exposed-161-r2dbc-vector assertPublishedGraph \
  --dependency-verification=strict --no-daemon --no-configuration-cache
python3 consumer-fixtures/exposed-161-r2dbc-vector/scripts/verify_upstream_provenance.py \
  --root consumer-fixtures/exposed-161-r2dbc-vector/scripts
```

The graph assertion is fail-closed and rejects JDBC/R2DBC-DAO leakage. Snapshot
coordinates are pinned by the checked-in manifest and signer trust file, while
Maven Central dependencies remain protected by Gradle verification metadata. Do
not refresh verification metadata without reviewing the resulting diff.
