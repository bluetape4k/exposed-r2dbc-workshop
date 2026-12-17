# Exposed 1.6.1 R2DBC 낙관적 동시성 consumer fixture

[English](README.md) | 한국어

이 standalone fixture는 게시된 `Exposed 1.6.1` R2DBC DSL과
`bluetape4k-exposed-r2dbc:2.2.0-SNAPSHOT` 좌표를 소비한다. workshop 루트
catalog와 분리하여 project substitution이 아닌 published-coordinate
consumer가 낙관적 동시성 계약을 증명하도록 한다.

현재 게시된 R2DBC artifact는 legacy `bluetape4k-exposed-dao` bridge를
노출하여 `exposed-jdbc`를 전이한다. fixture는 이 edge를 명시적으로 제외하고,
production 이슈
[#1022](https://github.com/bluetape4k/bluetape4k-exposed/issues/1022)가 누수를
제거할 때까지 graph assertion을 fail-closed로 유지한다. 이 workaround는
검증 증거의 일부이며, 수정되지 않은 published graph가 이미 R2DBC-only라는
주장이 아니다.

## 검증하는 계약

- `VersionedRecord`와 `R2dbcRepository.updateByIdOptimistic(record = ...)`가
  하나의 조건부 statement에서 업무 데이터와 version을 갱신한다.
- stale writer는 관찰한 version을 담은 `OptimisticLockConflictException`을
  받고, 없는 ID는 `OptimisticLockMissingRowException`을 받는다.
- 독립적인 두 R2DBC writer가 같은 version을 읽어도 하나만 commit할 수 있다.
- 충돌 시 caller transaction이 rollback되고, 최신 version을 다시 읽은 retry가
  성공한다.
- update callback의 `CancellationException`이 변환되지 않고 그대로 전파된다.
- 기본 계약 DB는 H2 R2DBC다. `R2DBC_POSTGRESQL_URL`이 전용 DB를 가리킬 때만
  PostgreSQL 계약을 순차 실행한다.
- published graph가 JDBC/DAO artifact 유입을 거부하고 R2DBC H2 driver가
  embedded H2 engine을 소유하는지 검증한다. assertion은 위 #1022 bridge
  exclusion 이후 실행된다.

repository helper는 transaction, retry, cancellation wrapper를 만들지 않는다.
각 `suspendTransaction` 경계와 rollback, 최신 version 재조회·retry는
production API 계약과 동일하게 caller가 소유한다.

## 실행

```bash
./gradlew -p consumer-fixtures/exposed-161-r2dbc-optimistic-lock cleanTest test \
  assertPublishedGraph --refresh-dependencies \
  --dependency-verification=strict --no-daemon --no-configuration-cache
```

PostgreSQL 검증은 명시적인 순차 실행이다. 환경 변수가 없으면 테스트를
skip하고 H2 결과를 PostgreSQL 증거로 표시하지 않는다.

```bash
R2DBC_POSTGRESQL_URL='r2dbc:postgresql://user:pass@host:5432/database' \
  ./gradlew -p consumer-fixtures/exposed-161-r2dbc-optimistic-lock test \
  --tests 'consumer.R2dbcOptimisticLockConsumerTest.published optimistic repository contract runs sequentially on PostgreSQL' \
  --dependency-verification=strict --no-daemon --no-configuration-cache
```

이 명령은 전용 PostgreSQL DB에 대해 실행하며 테스트가 서버 프로세스를
생성하거나 소유하지는 않는다.

## Provenance

snapshot artifact는 Gradle verification metadata로 고정한다. Maven Central에
SHA-256 sidecar가 없는 artifact는 `scripts/verify_upstream_provenance.py`가
SHA-1 sidecar와 고정 PGP fingerprint를 함께 검사한다. 검증하지 않은
`--write-verification-metadata` 갱신으로 이 검사를 대체하지 않는다.
