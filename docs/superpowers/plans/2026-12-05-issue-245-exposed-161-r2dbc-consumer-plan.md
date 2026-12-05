# Issue #245 Exposed 1.6.1 R2DBC/DAO 소비자 검증 Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox syntax for tracking.

**Goal:** JetBrains Exposed 1.6.1 R2DBC DAO와 bluetape4k R2DBC DAO published
consumer를 실행하여 newSuspend, relation Flow, attach, opt-in과 caller-owned
lifecycle 계약을 고정한다.

**Architecture:** producer/fixture preflight가 통과한 뒤에만 catalog와 기존
module을 변경한다. root settings에 포함하지 않는 standalone fixture가
2.2.0-SNAPSHOT published boundary와 positive/negative opt-in을 검증한다.
production API와 dependencies repository는 수정하지 않는다.

**현재 실행 상태 (2026-12-05):** Task 1과 Task 2의 fixture, published graph,
positive/negative opt-in, lifecycle/rollback 테스트와 승인된 SHA-1+PGP fallback
provenance가 통과했다. H2 2.4.240과 Kotlin Gradle plugin marker의 중앙
`.sha256` sidecar는 HTTP 404이며, H2의 미게시 `.module`은 POM/JAR provenance가
검증되는 경우 허용한다. standalone fixture CI job과 Python 3.11 실행 환경도
등록했으며, 다음 단계는 Task 3 전역 정렬이다.

## 변경 파일 지도

| 책임 | 경로 |
|---|---|
| catalog/BOM | gradle/libs.versions.toml, build.gradle.kts |
| crypt/json | 06-advanced/01-exposed-r2dbc-crypt, 06-advanced/04-exposed-r2dbc-json |
| DAO consumer | 06-advanced/07-exposed-r2dbc-custom-entities/build.gradle.kts, src/test/**/ExposedR2dbcDaoConsumerTest.kt |
| Spring graph/lifecycle | 09-spring/06-exposed-spring-boot-r2dbc-repository/build.gradle.kts, src/test/**/ProductTransactionServiceTest.kt |
| published fixture | consumer-fixtures/exposed-161-r2dbc-dao/settings.gradle.kts, build.gradle.kts, gradle/verification-metadata.xml, scripts/verify_upstream_provenance.py, src/test/**, src/no-opt-in/** |
| fixture CI | .github/workflows/ci.yml (standalone published-coordinate fixture job and evidence upload) |
| evidence/docs | affected README*, CHANGELOG.md, docs/superpowers/evidence/, docs/superpowers/reviews/, docs/lessons/ |

## Task 1: baseline와 최소 standalone fixture 작성

- [x] develop baseline을 고정한다. ./gradlew test를 실행하고 XML
  executed/failure/error/skipped를 기록한다.
- [x] root settings에 include하지 않는 fixture(settings, build, positive DAO
  test, explicit `noOptIn` source set)를 먼저 만든다. Maven Central과
  https://central.sonatype.com/repository/maven-snapshots/만 허용하고
  mavenLocal(), project(...), includeBuild, substitution을 금지한다.
- [x] fixture에 Exposed DAO R2DBC 1.6.1, Bluetape DAO 2.2.0-SNAPSHOT,
  provider BOM과 허용된 `io.r2dbc:r2dbc-h2`를 선언하고
  `com.h2database:h2`는 선언하지 않는다. `bluetape4kSnapshotVersion`
  property 하나로 BOM과 모든 Bluetape 개발선 coordinate를 고정하고,
  2.2.0-SNAPSHOT metadata가 가리키는 timestamped POM/.module/JAR 좌표와
  resolution report를 이 property에 대조한다.
- [x] positive source는 `@OptIn(ExperimentalR2dbcDaoApi::class)` 또는 명시적
  동일 compiler option을 사용하고, `noOptIn` source set과 등록된
  `compileNoOptInKotlin` task는 Exposed opt-in compiler argument 없이 실행한다.

## Task 2: producer provenance와 positive/negative gate

- [x] catalog PR #298 SHA d9ad1af37d20545fa97af1c0d01ec05542a92e77와
  2.2.0-SNAPSHOT metadata, timestamped POM/.module/JAR를 HTTP로 확인한다.
- [x] `dependencyInsight --dependency bluetape4k-dependencies`와
  `dependencyInsight --dependency bluetape4k-exposed-r2dbc-dao` 결과에서
  selected timestamp가 `bluetape4kSnapshotVersion` 및 verification metadata와
  일치하는지 assertion한다. 두 명령 모두
  `--configuration testRuntimeClasspath --no-daemon --no-configuration-cache`를
  포함한다.
  ./gradlew -p consumer-fixtures/exposed-161-r2dbc-dao dependencyInsight --dependency bluetape4k-dependencies --configuration testRuntimeClasspath --no-daemon --no-configuration-cache
  ./gradlew -p consumer-fixtures/exposed-161-r2dbc-dao dependencyInsight --dependency bluetape4k-exposed-r2dbc-dao --configuration testRuntimeClasspath --no-daemon --no-configuration-cache
- [x] central upstream checksum/signature와 대조한 version-controlled
  gradle/verification-metadata.xml을 작성하고 docs/superpowers/evidence에
  SHA-256을 보존한다. 단순 TOFU는 허용하지 않는다. `.sha256`가 404인 H2
  POM/JAR와 Kotlin plugin marker POM은
  `scripts/verify_upstream_provenance.py`가 SHA-1 sidecar, PGP `.asc`, pinned
  signer fingerprint를 모두 확인한다. H2의 미게시 `.module`은 이 fallback
  정책에서 명시적으로 허용하고 evidence에 기록한다.
- [x] 다음 명령을 repository root에서 실행한다. positive graph,
  compile, test는 expected exit 0이고 negative compile은 expected non-zero다.
  ./gradlew -p consumer-fixtures/exposed-161-r2dbc-dao dependencies --configuration testRuntimeClasspath --no-daemon --no-configuration-cache
  ./gradlew -p consumer-fixtures/exposed-161-r2dbc-dao dependencyInsight --dependency exposed-dao-r2dbc --configuration testRuntimeClasspath --no-daemon --no-configuration-cache
  ./gradlew -p consumer-fixtures/exposed-161-r2dbc-dao compileTestKotlin test --no-daemon --no-configuration-cache
  ./gradlew -p consumer-fixtures/exposed-161-r2dbc-dao compileNoOptInKotlin --no-daemon --no-configuration-cache
  python3 consumer-fixtures/exposed-161-r2dbc-dao/scripts/verify_upstream_provenance.py
- [x] graph에 exposed-dao-r2dbc와 Bluetape DAO만 포함되고 exposed-dao,
  exposed-jdbc, exposed-migration-r2dbc, exposed-migration-jdbc, 그리고
  직접 선언한 `com.h2database:h2`, `org.postgresql:postgresql`, `com.mysql:mysql-connector-j`,
  `org.mariadb.jdbc:mariadb-java-client`, `com.microsoft.sqlserver:mssql-jdbc`,
  `com.oracle.database.jdbc:ojdbc11`, local project artifact가 제외되고
  `io.r2dbc:r2dbc-h2`만 직접 선언되는지 좌표로 검사한다. `r2dbc-h2` 공식 POM이
  제공하는 `com.h2database:h2` embedded engine transitive edge는 허용하되,
  해당 edge가 `r2dbc-h2`에서만 유입되는지 함께 확인한다. 직접 H2 선언과
  `ExperimentalR2dbcDaoApi`
  diagnostic 없는 negative 결과, SHA-1/PGP mismatch 또는 fingerprint drift이면
  Task 3으로 진행하지 않고 BLOCKED evidence를 남긴다. `.sha256` 404만으로는
  차단하지 않으며 승인된 fallback provenance를 요구한다.
- [x] `.github/workflows/ci.yml`에 `consumer-fixture-r2dbc-dao` job을 추가한다.
  exact-head PR에서 setup-java/setup-gradle 후 positive graph/compile/test와
  `compileNoOptInKotlin` expected failure를 실행한다. no-opt-in 명령은 non-zero
  status와 `ExperimentalR2dbcDaoApi` diagnostic을 확인하는 controlled step으로
  감싸며, selected timestamp/resolution report/checksum/diagnostic/test XML을
  `consumer-fixture-${{ github.sha }}-${{ github.run_attempt }}-r2dbc-{positive-graph|positive-compile|positive-test|negative-compile|resolution|checksum}`
  이름으로 upload한다. stage 집합은 위 이름으로 고정하고 retry는
  `${{ github.run_attempt }}`를 증가시키며 기존 artifact를 덮어쓰지 않는다.

## Task 3: 전역 catalog/BOM과 alias

- [ ] Task 2 PASS 후 exposed와 jetbrains-exposed-bom을 1.6.1,
  bluetape4k-dependencies를 2.2.0-SNAPSHOT으로 맞춘다.
  r2dbc-postgresql 1.1.1.RELEASE는 보존한다.
- [ ] jetbrains-exposed-dao-r2dbc와 exposed-r2dbc-dao versionless alias를
  추가한다.
- [ ] root build convention의 api/implementation/testImplementation에
  org.jetbrains.exposed:exposed-bom:1.6.1 platform을 추가한다.
- [ ] 모든 Exposed configuration의 selected 1.6.1과 requested/selected graph를
  fail-closed로 확인한다.

## Task 4: crypt/json TDD

- [ ] Hasher nullable round-trip, Hashed 재할당, BCrypt cost metadata와 truth
  table을 검증한다. same algorithm/cost 차이는 matches=true, algorithm/pepper
  tag 불일치와 malformed format은 controlled false, cross-column policy
  불일치는 거부, old verifier 성공 후에만 DelegatingPasswordEncoder migration을
  수행한다. 실제 `Pbkdf2Hasher`는 test-only low iterations로 같은 secret이
  성공하고 secret 변경이 실패하는지 검증하며, low iterations는 production
  권장값 대체가 아니다.
- [ ] JSON 특수문자와 "' OR 1=1 --" payload를 prepared parameter로 조회하고 raw
  stringLiteral을 금지한다. generated SQL에 payload literal이 없고 bind
  placeholder가 있는지 assertion한다.
- [ ] appender scan으로 plaintext, encoded hash, SQL credential 비노출을 고정한다.
- [ ] targeted RED → 최소 수정 → targeted GREEN 순서를 지킨다.

## Task 5: R2DBC DAO와 Spring consumer TDD

- [ ] custom-entities module에 published DAO aliases만 test scope로 추가한다.
- [ ] newSuspend로 parent/child를 만들고 relation Flow cardinality를 최대 2로
  고정한다. Flow의 toList/count는 transaction 안에서만 실행한다.
- [ ] 다음 transaction의 attach/update, 예외 후 rollback, transaction 밖 Flow
  수집 실패, caller-owned pool 재사용을 검증한다. rollback은 baseline row와
  tentative row를 별도 transaction에서 확인하여 변경 원상복구와 tentative row
  부재를 assertion하고, cancellation 경로와 별도 evidence로 기록한다.
- [ ] 동일 caller-owned R2dbcDatabase와 pool size 2를 공유하는 두 transaction을
  CompletableDeferred barrier로 겹치게 실행하고 `withTimeout(10.seconds)` 안에서
  barrier 통과, 서로 다른 connection/transaction 식별 결과, 후속 pool 재사용을
  assertion한다. timeout/실패 시 child를 `cancelAndJoin`하고 active child와
  대기 connection이 남지 않았음을 확인한다.
- [ ] Spring repository module에 두 published DAO alias를 test scope로 추가하고
  caller-owned transaction 재사용 테스트를 확장한다.
- [ ] 두 locale README의 기존 JDBC DAO 예제를 published R2DBC DAO 예제로
  교체한다. 예제에는 `@OptIn(ExperimentalR2dbcDaoApi::class)`, caller-owned
  `R2dbcDatabase`, `withTransaction`, `newSuspend`, transaction 내부 relation
  Flow materialization, 다음 transaction의 `attach`/update를 포함하고
  transaction 밖 Entity/Flow 사용 금지와 unsupported boundary를 설명한다.
- [ ] Spring README 한영판에 DTO 중심 `ExposedR2dbcRepository`와 Entity 중심
  DAO API의 소유권·transaction·사용 목적 비교표를 추가하고, 두 API를 서로
  대체하거나 하나의 repository 계약으로 혼합하지 않는다고 명시한다.
- [ ] test를 RED로 확인한 뒤 최소 consumer 구현을 하고 GREEN을 재실행한다.

## Task 6: 전체 검증과 문서

- [ ] producer preflight → fixture positive/negative → H2 targeted → affected
  module compile/test → 전체 test/detekt → PostgreSQL 순서를 지킨다.
- [ ] backend는 --max-workers=1로 하나씩 실행하고 최대 1회 retry를 허용한다.
  첫 실패/retry-green/skip를 분리 기록하고 각 retry 전후 fixture/DB cleanup과
  evidence 파일을 분리한다. fixture timeout은 5분, full-suite와 각
  Testcontainers backend timeout은 20분으로 제한한다.
- [ ] test XML, graph, checksums, lifecycle/cancellation/rollback/pool evidence,
  log scan, diff check와 locale parity를 보존한다.
- [ ] README/CHANGELOG/review/lesson에 1.6.1, `2.2.0-SNAPSHOT`은 검증된
  timestamp를 고정한 개발선이며 안정판 권고가 아니라는 점, DAO API와
  benchmark N/A를 한영으로 기록한다. fixture 실행법에는 positive compile/run,
  no-opt-in expected non-zero와 `ExperimentalR2dbcDaoApi` diagnostic을
  성공 증거로 설명한다.
- [ ] test XML, graph, checksums, lifecycle/cancellation/rollback/pool evidence,
  log scan, diff check와 locale parity를 보존하고, exact-head/attempt/backend/
  stage key로 retry evidence가 덮어써지지 않는지 확인한다.
- [ ] clean worktree와 exact HEAD를 확인하고 Lore commit 및 Fixes #245 PR을 준비한다.

## Rollback

검증 실패 시 catalog/BOM → standalone fixture → module tests/docs 순서로 되돌린다.
local dependency substitution, JDBC DAO import, production helper, Tink MAC 변환은
사용하지 않는다.
