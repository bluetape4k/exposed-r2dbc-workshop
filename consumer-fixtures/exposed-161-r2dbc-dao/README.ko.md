# Exposed 1.6.1 R2DBC DAO 고급 consumer fixture

[English](README.md) | 한국어

이 standalone fixture는 게시된 `Exposed 1.6.1` R2DBC DAO와
`bluetape4k-exposed-r2dbc-dao:2.2.0-SNAPSHOT` 좌표를 소비한다. workshop 루트
catalog와 의도적으로 분리하여 project dependency substitution 없이 published
graph, opt-in 경계, JDBC DAO 비유입을 검증한다.

## 검증하는 계약

- 호출자가 소유한 `ExposedR2dbcDaoSupport.withTransaction` 안에서
  `newSuspend`, 관계 `Flow` materialization, `attach()`를 사용한다.
- 빈 입력·누락 ID·중복 ID를 포함한 `findByIds` / `forIds`를 검증한다.
- 누락·비고유 조건을 포함한 `findByIdAndUpdate`와
  `findSingleByAndUpdate`를 검증한다.
- 변경 추적 flush 경계와 `reload(entity, flush = true)`를 검증한다.
- Flow cancellation, tentative child rollback, 단일 connection caller-owned
  pool 재사용을 검증한다.
- Kotlin `Uuid`, Java `UUID`, KSUID, KSUID-millis, Snowflake, ULID,
  time-based UUID Base62 ID용 published wrapper를 검증한다. H2에서 생성,
  조회, `forIds`, 관계 `Flow`, 삭제, 정렬 계약을 포함한다.
- `R2DBC_POSTGRESQL_URL`이 전용 데이터베이스를 가리킬 때만 활성화되는
  PostgreSQL 순차 계약 테스트를 제공한다.
- published graph, JDBC DAO 제외, `ExperimentalR2dbcDaoApi` 미옵트인 컴파일
  실패를 검증한다.

Entity와 관계 `Flow`는 transaction이 닫히기 전에 수집한다. 애플리케이션이
소유한 `R2dbcDatabase`와 pool의 생성·종료는 fixture의 caller-owned lifecycle
계약에 따라 테스트가 명시적으로 정리한다. ID wrapper 계약은
[exposed-workshop#287](https://github.com/bluetape4k/exposed-workshop/issues/287)의
published consumer counterpart이며
[exposed-r2dbc-workshop#251](https://github.com/bluetape4k/exposed-r2dbc-workshop/issues/251)에서
추적한다.

## 실행

```bash
./gradlew -p consumer-fixtures/exposed-161-r2dbc-dao cleanTest test \
  assertPublishedGraph --refresh-dependencies \
  --dependency-verification=strict --no-daemon --no-configuration-cache

./gradlew -p consumer-fixtures/exposed-161-r2dbc-dao compileNoOptInKotlin \
  --refresh-dependencies --dependency-verification=strict \
  --no-daemon --no-configuration-cache
```

두 번째 명령은 `ExperimentalR2dbcDaoApi` 진단과 함께 실패해야 한다. 이는
consumer가 깨진 것이 아니라 의도적으로 확인하는 controlled negative compile이다.

fixture의 기본 DB는 H2 R2DBC다. PostgreSQL 계약은 순차 lane에서 명시적으로
활성화하며, PostgreSQL 환경이 없으면 H2 결과를 성공으로 바꾸지 않고 skip
사유를 별도로 기록한다.

```bash
R2DBC_POSTGRESQL_URL='r2dbc:postgresql://user:pass@host:5432/database' \
  ./gradlew -p consumer-fixtures/exposed-161-r2dbc-dao test \
  --tests 'consumer.Exposed161R2dbcDaoConsumerTest.published R2DBC DAO contract runs sequentially on PostgreSQL' \
  --dependency-verification=strict --no-daemon --no-configuration-cache
```

이 명령은 전용 PostgreSQL 데이터베이스에 대해 순차적으로 실행한다. 테스트가
서버 프로세스를 생성하거나 소유하지는 않는다.

published ID wrapper 계약은 H2에서 독립적으로 실행할 수 있다.

```bash
./gradlew -p consumer-fixtures/exposed-161-r2dbc-dao test \
  --tests 'consumer.Exposed161R2dbcDaoIdConsumerTest.published ID wrapper가 H2 R2DBC에서 생성 조회 관계 삭제와 정렬을 제공한다' \
  --dependency-verification=strict --no-daemon --no-configuration-cache
```

PostgreSQL counterpart는 명시적으로 활성화하고 순차 실행한다.

```bash
R2DBC_POSTGRESQL_URL='r2dbc:postgresql://user:pass@host:5432/database' \
  ./gradlew -p consumer-fixtures/exposed-161-r2dbc-dao test \
  --tests 'consumer.Exposed161R2dbcDaoIdConsumerTest.published ID wrapper contract runs sequentially on PostgreSQL' \
  --dependency-verification=strict --no-daemon --no-configuration-cache
```

## Provenance

snapshot artifact는 Gradle verification metadata로 고정한다. Maven Central에
SHA-256 sidecar가 없는 artifact는 `scripts/verify_upstream_provenance.py`가
SHA-1 sidecar와 고정 PGP fingerprint를 함께 검사한다. 검증하지 않은
`--write-verification-metadata` 갱신으로 이 검사를 대체하지 않는다.
