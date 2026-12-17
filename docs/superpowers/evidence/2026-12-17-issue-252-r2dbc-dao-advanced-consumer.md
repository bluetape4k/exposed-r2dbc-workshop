# Issue #252 R2DBC DAO 고급 consumer 증거

## 범위와 판정

- 대상: `exposed-r2dbc-workshop#252`
- fixture: `consumer-fixtures/exposed-161-r2dbc-dao`
- 게시 좌표: JetBrains Exposed `1.6.1`, Bluetape `2.2.0-SNAPSHOT`
- 격리 branch: `feat/issue-252-r2dbc-dao-advanced-consumer`
- 판정: 고급 Entity API, transaction-bound `Flow`, caller-owned pool lifecycle,
  dependency graph, opt-in 경계, H2와 PostgreSQL 순차 계약이 로컬에서 통과했다.
  hosted CI와 PR merge는 이 기록 시점에 아직 남아 있다.

## 구현 계약

- `findByIds`와 `forIds`의 empty/missing/duplicate ID 경계를 검증한다.
- `findByIdAndUpdate`와 `findSingleByAndUpdate`의 성공·누락·비고유 predicate를
  검증한다.
- `reload(entity)`의 기본 flush 경계와 `reload(entity, flush = true)`를 검증한다.
- relation `Flow`는 transaction 내부에서 수집하고, cancellation 시 tentative
  child가 rollback되며 단일 connection caller-owned pool이 재사용되는지 검증한다.
- JDBC `exposed-dao`/`exposed-jdbc`가 graph에 유입되지 않는지 검증한다.
- PostgreSQL 테스트는 `R2DBC_POSTGRESQL_URL`이 전용 DB를 가리킬 때만 켜지는
  별도 순차 테스트로 두고, 기본 H2 결과와 섞지 않는다.

## 실행 증거

### H2 기본 경로

```text
./gradlew -p consumer-fixtures/exposed-161-r2dbc-dao cleanTest test assertPublishedGraph \
  --refresh-dependencies --dependency-verification=strict \
  --no-daemon --no-configuration-cache
EXIT=0
BUILD SUCCESSFUL
R2DBC_DAO_FORBIDDEN=[]
R2DBC_DAO_GRAPH_SIZE=122
```

XML 결과는 `tests=5`, `failures=0`, `errors=0`, `skipped=1`이며, 유일한 skip은
`R2DBC_POSTGRESQL_URL`이 없는 환경의 PostgreSQL 게이트다. H2의 5개 계약 테스트는
모두 실행·통과했다.

### PostgreSQL 순차 경로

임시 PostgreSQL 17 컨테이너를 기동하여 전용 `dao_consumer` 데이터베이스를
사용하고, 다음 테스트를 단독으로 실행했다. 컨테이너는 테스트 후 제거했다.

```text
R2DBC_POSTGRESQL_URL='r2dbc:postgresql://postgres:postgres@127.0.0.1:55432/dao_consumer?schema=public' \
./gradlew -p consumer-fixtures/exposed-161-r2dbc-dao cleanTest test \
  --tests 'consumer.Exposed161R2dbcDaoConsumerTest.published R2DBC DAO contract runs sequentially on PostgreSQL' \
  --refresh-dependencies --dependency-verification=strict \
  --no-daemon --no-configuration-cache
EXIT=0
BUILD SUCCESSFUL
```

해당 XML은 `tests=1`, `failures=0`, `errors=0`, `skipped=0`이다. 테스트는
`exposed-dao-r2dbc:1.6.1`, `findByIds`, `findByIdAndUpdate`, relation `Flow`를
PostgreSQL transaction 안에서 순차적으로 소비한다.

### 의도된 negative compile

```text
./gradlew -p consumer-fixtures/exposed-161-r2dbc-dao compileNoOptInKotlin \
  --refresh-dependencies --dependency-verification=strict \
  --no-daemon --no-configuration-cache
EXPECTED_NEGATIVE_EXIT=1
```

`NoOptInConsumer.kt`에서 `ExperimentalR2dbcDaoApi` opt-in 요구 진단이 확인됐다.
이는 consumer build 실패가 아니라 experimental API 경계를 고정하는 controlled
negative gate다.

### Published graph

`dependencyInsight`와 `assertPublishedGraph`가 다음 게시 좌표를 선택했다.

```text
io.github.bluetape4k.exposed:bluetape4k-exposed-r2dbc-dao:2.2.0-SNAPSHOT:20261216.091653-14
org.jetbrains.exposed:exposed-dao-r2dbc:1.6.1
org.jetbrains.exposed:exposed-r2dbc:1.6.1
io.r2dbc:r2dbc-h2:1.1.0.RELEASE
org.postgresql:r2dbc-postgresql:1.1.1.RELEASE (testRuntimeOnly)
R2DBC_DAO_FORBIDDEN=[]
```

`com.h2database:h2`는 직접 선언하지 않고 `r2dbc-h2`가 소유한 transitive edge만
허용한다. `mavenLocal`, `includeBuild`, project substitution은 fixture에 없다.

## Provenance와 verification metadata

초기 strict 실행은 12월 5일 snapshot hash가 현재 Central snapshot 바이트와
달라 실패했다. 현재 timestamped 좌표의 POM/module/JAR 바이트와 Central
sidecar를 대조한 뒤 `verification-metadata.xml`에 `also-trust`를 추가하여
재현 가능한 strict 실행으로 복구했다. `r2dbc-pool:1.0.2.RELEASE`는 Central
`.sha256`가 404여서 SHA-1 sidecar와 고정 PGP fingerprint
`EF6AD6684034B0CB67A9B5714406B84C1661DCD1`를 검증했다.

```text
python3 consumer-fixtures/exposed-161-r2dbc-dao/scripts/verify_upstream_provenance.py
UPSTREAM_PROVENANCE_OK:sha256-or-sha1-plus-pgp
```

H2, Kotlin plugin marker, `r2dbc-pool`의 SHA-256·SHA-1·서명 검증 결과를
스크립트가 출력했다. PostgreSQL driver는 Central SHA-256 sidecar가 있는
`1.1.1.RELEASE` 좌표이며 Gradle strict metadata에 고정했다.

## 실패·재시도·skip 분리

| 단계 | 결과 | 원인/처리 |
|---|---|---|
| 최초 strict baseline | 실패 | 이전 snapshot verification hash가 현재 게시 바이트와 불일치. Central sidecar 대조 후 metadata를 갱신했다. |
| 최초 negative compile wrapper | 실패 | zsh 예약 변수 `status` 사용으로 셸 자체가 중단됐다. `rc`로 바꿔 같은 Gradle 명령을 재실행했고 API 진단/exit 1을 확인했다. |
| H2 기본 suite의 PostgreSQL test | skip | `R2DBC_POSTGRESQL_URL` 부재. H2 green으로 PostgreSQL green을 대체하지 않았다. |
| PostgreSQL gated suite | 통과 | 임시 PostgreSQL 17 컨테이너에서 순차 실행 후 컨테이너 제거. |

## 추가 정적 검증

```text
git diff --check                    PASS
actionlint .github/workflows/ci.yml  EXIT=0
```

전체 workshop의 모든 모듈을 재빌드하는 명령은 이 consumer fixture 범위를 넘어
실행하지 않았다. PR hosted CI에서 fixture job과 repository matrix를 exact head로
재검증해야 한다.
