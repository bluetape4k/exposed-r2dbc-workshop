# Issue #249 Exposed tenant R2DBC adapter consumer 구현 계획

## 목표와 선행 조건

설계 명세는
[`2026-12-17-issue-249-tenant-consumer-design.md`](../specs/2026-12-17-issue-249-tenant-consumer-design.md)로
승인됐다. 이 계획은 기존
`10-multi-tenant/04-connection-factory-per-tenant-spring-webflux`를 확장해
published `TenantR2dbcResourceRegistry`를 실제 소비하고, default database
fallback 없이 tenant context에서 명시적 `R2dbcDatabase`를 선택하도록 한다.

작업 worktree와 branch:

- worktree: `/Users/debop/work/bluetape4k/exposed-r2dbc-workshop/.worktrees/feat/issue-249-tenant-example`
- branch: `feat/issue-249-tenant-example`
- base: `origin/develop` (`64d4f08ce8cb4d928d3bb7733146805de76eb83a`)
- issue: [`exposed-r2dbc-workshop#249`](https://github.com/bluetape4k/exposed-r2dbc-workshop/issues/249)

## Task 0 — 기준선과 published preflight

1. 현재 branch가 `origin/develop`과 동일하고 설계·리뷰 문서 외 dirty file이
   없는지 확인한다.
2. Central Portal snapshots에서 다음 metadata/POM/JAR를 확인한다.
   - `org.jetbrains.exposed:exposed-bom:1.6.1`
   - `io.github.bluetape4k.exposed:bluetape4k-exposed-bom:2.2.0-SNAPSHOT`
   - `io.github.bluetape4k.exposed:bluetape4k-exposed-tenant-r2dbc:2.2.0-SNAPSHOT`
3. 현재 module의 H2 기준선 테스트를 실행하고 기존 default fallback 기대를
   기록한다.

```bash
./gradlew :04-connection-factory-per-tenant-spring-webflux:test -PuseDB=H2 \
  --no-daemon --console=plain
```

artifact가 404이거나 timestamp/checksum이 바뀌면 구현을 시작하지 않고
published preflight를 BLOCKED로 남긴다.

## Task 1 — RED: consumer API와 no-fallback/lifecycle 계약 추가

### 변경 파일

- `gradle/libs.versions.toml` — alias 선언만 추가한다. dependency graph GREEN은
  Task 2에서 확인한다.
- `10-multi-tenant/04-connection-factory-per-tenant-spring-webflux/src/test/kotlin/exposed/r2dbc/multitenant/connectionfactory/config/ConnectionFactoryTenantR2dbcConfigTest.kt`
- `.../config/ConnectionFactoryTenantLifecycleTest.kt`
- `.../tenant/TenantRoutingConnectionFactoryTest.kt`
- `.../tenant/TenantR2dbcResourceRegistryTest.kt` (신규)
- `.../config/PostgreSQLTenantR2dbcResourceContractTest.kt` (신규)

### RED 테스트

1. `ConnectionFactoryTenantR2dbcConfigTest`가
   `TenantR2dbcResourceRegistry<Tenant>` bean과 `configuredTenants`를 주입받고,
   tenant A/B `databaseFor` exact lookup을 기대하도록 작성한다.
2. `TenantR2dbcResourceRegistryTest`에서 published API의
   `createBorrowed`, `createOwned`, `closeSuspending`을 호출한다.
   - borrowed close 후 입력 `R2dbcConnectionFactoryRegistry`와 두 pool은 열려
     있어야 한다.
   - owned close는 Exposed manager와 두 pool을 닫고 두 번째 close도 안전해야 한다.
   - unknown/closed lookup과 assembly 실패 cleanup을 고정한다.
3. `TenantRoutingConnectionFactoryTest`의 기존
   `no reactor tenant uses default tenant factory`를
   `context missing fails without default fallback`으로 바꾸고, context 없는
   `create()`가 controlled failure인지 기대한다.
4. `ConnectionFactoryTenantLifecycleTest`에 Spring context close가
   `TenantR2dbcResourceLifecycle.destroy()`를 통해 `closeSuspending()` 완료와
   pool disposal을 기다리는 테스트를 추가한다.
5. PostgreSQL contract test는 shared `TestDB.POSTGRESQL`과 기존
   Testcontainers fixture를 사용해 같은 registry/database selection을 검증한다.
   H2와 PostgreSQL을 같은 JVM에서 섞지 않는다.
6. 아직 production dependency alias와 configuration bean을 GREEN으로 만들지
   않은 상태에서 targeted compile/test를 실행해 unresolved import, missing bean,
   old fallback assertion 등의 RED 증거를 분리 저장한다.

```bash
./gradlew :04-connection-factory-per-tenant-spring-webflux:test \
  --tests '*TenantR2dbcResourceRegistryTest' \
  --tests '*TenantRoutingConnectionFactoryTest' \
  --no-daemon --console=plain
```

RED 완료 조건: 새 registry/lifecycle 테스트가 예상한 missing dependency/bean 또는
old fallback assertion으로 실패하고, 실패 로그가 환경·Docker 오류와 구분된다.

## Task 2 — GREEN: version alignment와 production consumer wiring

1. `gradle/libs.versions.toml`에 다음을 정확히 추가한다.

```toml
exposed-consumer = "1.6.1"
bluetape4k-exposed-snapshot = "2.2.0-SNAPSHOT"
jetbrains-exposed-bom-consumer = { module = "org.jetbrains.exposed:exposed-bom", version.ref = "exposed-consumer" }
bluetape4k-exposed-bom-snapshot = { module = "io.github.bluetape4k.exposed:bluetape4k-exposed-bom", version.ref = "bluetape4k-exposed-snapshot" }
bluetape4k-exposed-tenant-r2dbc-snapshot = { module = "io.github.bluetape4k.exposed:bluetape4k-exposed-tenant-r2dbc", version.ref = "bluetape4k-exposed-snapshot" }
```

2. target module `build.gradle.kts`에 두 BOM을
   `implementation(enforcedPlatform(...))`으로 선언하고 tenant adapter를
   implementation으로 추가한다. 기존 root stable `2.1.0` platform은 다른
   module에 유지한다.
3. `ConnectionFactoryTenantR2dbcConfig`에서 pool registry bean의 automatic
   `dispose` destroy method를 끄고, `TenantR2dbcResourceRegistry.createOwned`로
   tenant별 `R2dbcDatabase`를 조립한다. assembly는 `Dispatchers.IO`의
   `runBlocking` 안에서 `withTimeout(30.seconds)`로 제한하며 실패 시 이미 만든
   resource를 정리한다.
4. `TenantR2dbcResourceLifecycle : DisposableBean`을 추가한다.
   `destroy()`는 `runBlocking(Dispatchers.IO) { withTimeout(30.seconds) {
   registry.closeSuspending() } }`를 호출하고 예외를 누락하지 않는다. registry
   bean 자체는 `destroyMethod = ""`로 둔다.
5. `TenantTransactionExecutor`는 Reactor context에서 tenant를 읽고
   `registry.databaseFor(tenant)`를 `suspendTransaction(db = ...)`에 전달한다.
   context 없음·unknown·closed는 default tenant로 바꾸지 않고 실패시킨다.
6. `TenantRoutingConnectionFactory`는 class와 primary bean을 유지하되
   `setDefaultTargetConnectionFactory`를 제거하고 `setLenientFallback(false)`를
   유지한다. context 없는 `ConnectionFactory.create()`는 실패한다.
7. `DataInitializer`와 startup seeding도 registry가 제공하는 tenant별
   `R2dbcDatabase`를 사용한다. transaction 밖의 `Flow` collect와 전역 database
   transaction을 추가하지 않는다.

## Task 3 — GREEN 회귀 테스트와 문서

1. Task 1의 H2 registry/config/lifecycle/routing 테스트를 순차적으로 GREEN으로
   전환한다.
2. `PostgreSQLTenantR2dbcResourceContractTest`를
   `-PuseDB=POSTGRESQL`로 실행해 H2와 같은 exact lookup/transaction contract를
   확인한다. Docker/Colima가 healthy인지 먼저 확인하고, 환경 실패는 기능 실패와
   분리한다.
3. `README.md`와 `README.ko.md`에 다음을 같은 순서로 반영한다.
   - `2.2.0-SNAPSHOT` adapter와 Exposed 1.6.1 dependency 좌표
   - tenant context → shared pool registry → `R2dbcDatabase` → transaction 흐름
   - borrowed/owned lifecycle과 `closeSuspending()` 완료 경계
   - context 없는 routing/default global database 금지
   - JDBC counterpart issue/module 링크와 H2/PostgreSQL 명령
4. 기존 diagram은 실제 flow와 일치하는지 확인하고, 의미 변경이 없으면 수정하지
   않는다.

```bash
./gradlew :04-connection-factory-per-tenant-spring-webflux:test -PuseDB=H2 \
  --no-daemon --console=plain
./gradlew :04-connection-factory-per-tenant-spring-webflux:test -PuseDB=POSTGRESQL \
  --no-daemon --console=plain
```

## Task 4 — dependency graph·정적·문서 검증

```bash
./gradlew :04-connection-factory-per-tenant-spring-webflux:dependencyInsight \
  --dependency bluetape4k-exposed-tenant-r2dbc \
  --configuration runtimeClasspath --no-daemon --console=plain
./gradlew :04-connection-factory-per-tenant-spring-webflux:compileKotlin \
  --warning-mode all --no-daemon --console=plain
git diff --check
node /Users/debop/.codex/skills/bluetape-writer/scripts/audit-korean-terms.mjs --json \
  10-multi-tenant/04-connection-factory-per-tenant-spring-webflux/README.md \
  10-multi-tenant/04-connection-factory-per-tenant-spring-webflux/README.ko.md
```

dependencyInsight/graph의 허용 집합은 `org.jetbrains.exposed:* = 1.6.1`,
`io.github.bluetape4k.exposed:* = 2.2.0-SNAPSHOT`이다. 1.4.0/1.5.0 Exposed
edge, 2.1.0 Bluetape Exposed edge, local project artifact가 나오면 실패로
처리한다.

## Task 5 — 완료·PR 준비

- RED 로그와 GREEN 로그를 각각 `docs/testlogs/`에 보존한다.
- 변경된 API/KDoc와 README 한영 parity를 확인한다.
- PR 본문은 한국어로 작성하고 `Fixes #249`, JDBC counterpart #285,
  production #1006, exact-head CI 명령을 연결한다.
- single-developer lane 사람 리뷰는 `N/A (single-developer lane)`로 기록하되,
  exact-head CI, inline code review, dependency graph, H2/PostgreSQL evidence는
  생략하지 않는다.

## 실패 모드와 복구

| 실패 | 판정 | 복구 |
|---|---|---|
| `2.2.0-SNAPSHOT` metadata/POM/JAR 404 또는 checksum drift | published gate BLOCKED | source 변경 없이 metadata와 checksum 재확인 |
| tenant alias가 stable graph로 선택됨 | dependency alignment FAIL | enforced BOM과 금지 edge assertion 수정 |
| context 없는 routing이 성공함 | no-fallback FAIL | default target 제거와 routing test 수정 |
| `Mono<Void>` close signal이 await되지 않음 | lifecycle FAIL | `DisposableBean` wrapper와 closeSuspending 테스트 수정 |
| cancellation 후 pool 재사용 실패 | resource leak FAIL | timeout/cancelAndJoin 경계와 cleanup 순서 수정 |
| PostgreSQL Docker failure | 환경/기능 분리 필요 | Colima/Docker 상태를 기록하고 기능 test 결과와 별도 보고 |

rollback은 version catalog → lifecycle/config → executor/routing → tests/docs
순서로 원복한다. production adapter source와 중앙 dependencies repository는
수정하지 않는다.

## 완료 조건

- [ ] Task 1 RED 증거가 보존되고 Task 2~3에서 같은 테스트가 GREEN이다.
- [ ] tenant A/B, missing/unknown, no-default, borrowed/owned, close race,
      cancellation 후 pool 재사용이 검증된다.
- [ ] H2와 PostgreSQL이 별도 task로 통과한다.
- [ ] selected graph가 Exposed 1.6.1 및 Bluetape Exposed 2.2.0-SNAPSHOT으로
      고정되고 금지 edge가 없다.
- [ ] 영문·한국어 README parity, diff check, 한국어 용어 감사가 통과한다.
- [ ] PR이 `Fixes #249`와 exact-head CI evidence를 연결한다.
