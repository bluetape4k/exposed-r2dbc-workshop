# Issue #248 R2DBC 낙관적 동시성 consumer 증거

## 범위와 판정

- 대상: `exposed-r2dbc-workshop#248`
- fixture: `consumer-fixtures/exposed-161-r2dbc-optimistic-lock`
- 게시 좌표: JetBrains Exposed `1.6.1`, Bluetape `2.2.0-SNAPSHOT`
- 격리 branch: `feat/issue-248-r2dbc-optimistic-consumer`
- 판정: `VersionedRecord`, stale/missing conflict, two-writer race, rollback·retry,
  cancellation, H2와 PostgreSQL 순차 계약이 로컬에서 통과했다.

현재 게시된 `bluetape4k-exposed-r2dbc`는 legacy
`bluetape4k-exposed-dao -> exposed-dao -> exposed-jdbc` edge를 전이한다.
fixture는 이 edge를 명시적으로 제외하고 R2DBC-only graph를 fail-closed로
검증한다. 원인과 제거 작업은 production issue
[#1022](https://github.com/bluetape4k/bluetape4k-exposed/issues/1022)로 분리했다.

## 구현 계약

- `VersionedRecord` overload가 loaded version을 조건으로 business field와
  version을 원자적으로 갱신한다.
- stale writer는 `OptimisticLockConflictException`의 expected/actual version을
  받고, 없는 ID는 `OptimisticLockMissingRowException`을 받는다.
- 독립 R2DBC writer 두 개가 같은 version을 읽어도 하나만 성공한다.
- caller transaction의 충돌은 rollback되고, 최신 version을 읽은 retry가
  다음 version으로 성공한다.
- callback이 던진 `CancellationException`은 같은 인스턴스로 전파된다.
- PostgreSQL 테스트는 `R2DBC_POSTGRESQL_URL`이 있을 때만 별도 순차 실행한다.

## 실행 증거

### H2 기본 경로

```text
./gradlew -p consumer-fixtures/exposed-161-r2dbc-optimistic-lock cleanTest test assertPublishedGraph \
  --refresh-dependencies --dependency-verification=strict \
  --no-daemon --no-configuration-cache
EXIT=0
BUILD SUCCESSFUL
R2DBC_OPTIMISTIC_FORBIDDEN=[]
R2DBC_OPTIMISTIC_GRAPH_SIZE=123
```

XML 결과는 `tests=6`, `failures=0`, `errors=0`, `skipped=1`이다. 유일한 skip은
`R2DBC_POSTGRESQL_URL`이 없는 환경의 PostgreSQL 게이트이며, H2 다섯 계약은 모두
실행·통과했다.

### PostgreSQL 순차 경로

임시 PostgreSQL 17 컨테이너의 전용 `issue248` 데이터베이스에서 다음 테스트를
단독 실행하고 컨테이너를 제거했다.

```text
R2DBC_POSTGRESQL_URL='r2dbc:postgresql://postgres:postgres@127.0.0.1:32776/issue248' \
./gradlew -p consumer-fixtures/exposed-161-r2dbc-optimistic-lock test \
  --tests 'consumer.R2dbcOptimisticLockConsumerTest.published optimistic repository contract runs sequentially on PostgreSQL' \
  --refresh-dependencies --dependency-verification=strict \
  --no-daemon --no-configuration-cache
EXIT=0
BUILD SUCCESSFUL
tests=1, failures=0, errors=0, skipped=0
```

### Published graph와 provenance

`assertPublishedGraph`는 snapshot BOM, `bluetape4k-exposed-r2dbc`, Exposed
`core/r2dbc:1.6.1`, R2DBC H2 및 PostgreSQL R2DBC test driver를 선택했다.
`R2DBC_OPTIMISTIC_FORBIDDEN=[]`는 #1022 bridge exclusion 이후의 graph에 대한
결과이며, 수정되지 않은 게시 graph 자체가 이미 R2DBC-only라는 의미가 아니다.

```text
python3 consumer-fixtures/exposed-161-r2dbc-optimistic-lock/scripts/verify_upstream_provenance.py
UPSTREAM_PROVENANCE_OK:sha256-or-sha1-plus-pgp
```

H2, Kotlin plugin marker, `r2dbc-pool`의 SHA-256·SHA-1·고정 PGP fingerprint와
Gradle strict verification metadata를 확인했다.

## 정적 검증

```text
actionlint .github/workflows/ci.yml  PASS
git diff --check                    PASS
```

전체 workshop 모듈 재빌드는 이 fixture 범위를 넘어 실행하지 않았다. PR hosted
CI에서 exact head 기준 consumer fixture job과 기존 repository matrix를 재검증한다.
