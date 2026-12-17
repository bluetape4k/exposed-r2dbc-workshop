# Issue #249 Exposed tenant R2DBC adapter consumer 예제 설계

## 목표와 범위

[`exposed-r2dbc-workshop#249`](https://github.com/bluetape4k/exposed-r2dbc-workshop/issues/249)는
`tenant context → shared ConnectionFactory registry → Exposed R2dbcDatabase →
transaction` 흐름을 실제 소비자에서 검증한다. 상위 Epic은
[`bluetape4k-exposed#1003`](https://github.com/bluetape4k/bluetape4k-exposed/issues/1003),
생산자 계약은
[`bluetape4k-exposed#1006`](https://github.com/bluetape4k/bluetape4k-exposed/issues/1006),
JDBC counterpart는
[`exposed-workshop#285`](https://github.com/bluetape4k/exposed-workshop/issues/285)이다.

선택한 설계에 따라 새 example module을 만들지 않고 기존
`10-multi-tenant/04-connection-factory-per-tenant-spring-webflux`를 확장한다.
기존 Spring WebFlux routing factory는 유지하되, Exposed transaction의 실제
database는 정확한 tenant 키로 `TenantR2dbcResourceRegistry`에서 선택한다. 이를
통해 생산자 API 계약과 consumer 흐름을 맞춘다.

## 현재 근거

- module은 tenant별 H2 `ConnectionPool`을
  `R2dbcConnectionFactoryRegistry.owned`로 만들고, Reactor `Context`와
  `TenantRoutingConnectionFactory`를 사용한다.
- 현재 `TenantTransactionExecutor`는 routing `R2dbcDatabase` 하나를 사용하며,
  설정된 default tenant를 HTTP header 경로 밖의 Spring routing fallback으로
  사용할 수 있다. 이 구조만으로는 #1006의 `TenantR2dbcResourceRegistry` 소유권과
  `databaseFor(tenant)`를 consumer가 검증하지 못하므로, 구현에서 기본 factory를
  제거하고 context 없는 routing을 실패시키도록 바꾼다.
- 생산자 API는 `createBorrowed`와 `createOwned`를 제공한다. borrowed는 입력
  `R2dbcConnectionFactoryRegistry`를 닫지 않고 Exposed database manager만
  해제하며, owned는 두 자원을 함께 닫는다. unknown tenant와 closed registry는
  고정 fail-closed 오류로 실패한다.
- 현재 version catalog에는 tenant R2DBC alias가 없다. Central Portal 개발선 저장소는
  `io.github.bluetape4k.exposed:bluetape4k-exposed-tenant-r2dbc:2.2.0-SNAPSHOT`
  metadata를 제공하므로, 구현 시 catalog alias와 개발선 repository를 이
  example module의 소비 경계에만 추가하고 실제 timestamp/checksum은 CI
  preflight에서 고정한다. stable `2.1.0` BOM을 2.2.0으로 전역 변경하지 않는다.

## 선택한 설계: 기존 connection-factory module 확장

### 실행 흐름

1. `TenantFilter`가 `X-TENANT-ID`를 정규화하고 Reactor `Context`에 저장한다.
   missing, malformed, unknown header는 HTTP 400으로 종료한다.
2. `R2dbcConnectionFactoryRegistry.owned`가 tenant별 pool을 소유한다.
3. Spring configuration이 위 registry로부터
   `TenantR2dbcResourceRegistry.createOwned(...)`를 조립한다. database config는
   tenant별 connection factory와 동일한 dispatcher/options를 사용한다.
4. `TenantTransactionExecutor`가 Reactor context에서 exact tenant를 읽고
   `tenantResourceRegistry.databaseFor(tenant)`를 선택한 뒤
   `suspendTransaction(db = selectedDatabase)`를 실행한다. transaction 밖에서
   `R2dbcDatabase`나 `Flow`를 collect하지 않는다.
5. Spring context 종료는 `TenantR2dbcResourceLifecycle`의
   `DisposableBean.destroy()`를 통해 `closeSuspending()`의 완료를 기다린다.
   Exposed database manager를 먼저 unregister한 뒤 owned connection-factory
   registry를 종료하며, module test fixture에서 pool disposal까지 확인한다.

`TenantRoutingConnectionFactory`는 Spring Data R2DBC의 primary factory로 남기되,
`setDefaultTargetConnectionFactory`를 설정하지 않고 context 없는 lookup을
실패시킨다. Exposed transaction도 전역/default database 하나에 의존하지
않는다. 따라서 HTTP 경로의 tenant 선택과 Exposed database 선택이 같은 정확한
키로 검증된다. Ktor adapter나 global Exposed default database를 이 module에
추가하지 않는다.

### 변경 대상

1. `gradle/libs.versions.toml`에 `exposed-consumer = "1.6.1"`,
   `jetbrains-exposed-bom-consumer`, `bluetape4k-exposed-snapshot = "2.2.0-SNAPSHOT"`,
   `bluetape4k-exposed-bom-snapshot`, `bluetape4k-exposed-tenant-r2dbc-snapshot`
   alias를 추가한다. 개발선 repository는 root의 기존
   `central-portal-snapshots` 설정을 사용하며, `mavenLocal()`·project dependency·
   dependency substitution은 사용하지 않는다.

   TOML 선언은 다음 좌표로 고정한다.

   ```toml
   exposed-consumer = "1.6.1"
   bluetape4k-exposed-snapshot = "2.2.0-SNAPSHOT"
   jetbrains-exposed-bom-consumer = { module = "org.jetbrains.exposed:exposed-bom", version.ref = "exposed-consumer" }
   bluetape4k-exposed-bom-snapshot = { module = "io.github.bluetape4k.exposed:bluetape4k-exposed-bom", version.ref = "bluetape4k-exposed-snapshot" }
   bluetape4k-exposed-tenant-r2dbc-snapshot = { module = "io.github.bluetape4k.exposed:bluetape4k-exposed-tenant-r2dbc", version.ref = "bluetape4k-exposed-snapshot" }
   ```
2. `build.gradle.kts`는 `jetbrains-exposed-bom-consumer`와
   `bluetape4k-exposed-bom-snapshot`을 module의
   `implementation(enforcedPlatform(...))`으로 명시하고 tenant adapter alias를
   production implementation으로 선언한다. 기존 stable
   `bluetape4k-dependencies:2.1.0` 플랫폼은 다른 module에 유지하되, 이 module의
   허용 selected graph는 `org.jetbrains.exposed:* = 1.6.1`,
   `io.github.bluetape4k.exposed:* = 2.2.0-SNAPSHOT`으로 고정한다. 1.4.0/1.5.0
   Exposed edge와 2.1.0 Bluetape Exposed edge는 `dependencyInsight` assertion에서
   금지한다. 기존 `exposed-r2dbc`/pool/tenant dependencies는 중복 import하지
   않는다.
3. `ConnectionFactoryTenantR2dbcConfig`에 published
   `TenantR2dbcResourceRegistry<Tenant>` bean을 추가한다. registry bean 자체는
   `destroyMethod = ""`로 두고, 별도의 `TenantR2dbcResourceLifecycle` bean이
   `DisposableBean.destroy()`에서
   `runBlocking(Dispatchers.IO) { withTimeout(30.seconds) { registry.closeSuspending() } }`
   를 호출해 `Mono<Void>` close signal이 실제로 완료될 때까지 기다린다. pool
   registry도 lifecycle wrapper가 소유하도록 중복 `dispose()` destroy method를
   끄고, Spring context close가 Exposed manager unregister와 pool disposal을
   모두 완료하는 테스트를 둔다. bean 생성 중 suspend assembly가 필요하면 같은
   30초 제한을 적용하며, startup 실패 시 이미 만든 pool과 Exposed database가
   정리되는지 테스트한다.
4. `TenantTransactionExecutor`는 Reactor context의 tenant를 정확히 조회하여
   registry의 `databaseFor`를 전달한다. missing context와 closed registry는
   controlled fail-closed 오류로 남기며, default tenant를 조용히 선택하지 않는다.
5. 기존 테스트를 확장한다.
   - tenant A/B가 서로 다른 actor fixture를 읽는다.
   - missing/unknown context가 transaction 전에 실패한다.
   - `TenantR2dbcResourceRegistryTest.kt`에서 borrowed registry close가 input
     pool을 닫지 않고, owned registry close가 Exposed manager와 pool을
     idempotently 닫는지 확인한다.
   - close 중 lookup, assembly 실패 cleanup, cancellation 후 pool 재사용을
     `withTimeout`과 `cancelAndJoin`으로 검증한다.
   - H2 R2DBC module test fixture는 기존
     `ConnectionFactoryTenantR2dbcConfigTest`와
     `ConnectionFactoryTenantLifecycleTest`에 둔다.
   - `src/test/kotlin/exposed/r2dbc/multitenant/connectionfactory/config/PostgreSQLTenantR2dbcResourceContractTest.kt`를
     추가하고 shared `TestDB.POSTGRESQL`/기존 Testcontainers fixture를 사용한다.
     `-PuseDB=POSTGRESQL` 실행에서만 활성화하며 `-PuseDB=H2`와 같은 JVM에서
     섞지 않는다.
   - PostgreSQL에는 기존 catalog의 `r2dbc-postgresql`,
     `testcontainers-postgresql`만 추가하고 별도 DB fixture module은 만들지
     않는다.
6. `README.md`와 `README.ko.md`에 dependency coordinate, context-to-database
   흐름, borrowed/owned 표, no-global-default 계약, JDBC counterpart 링크를
   같은 구조로 기록한다. 기존 architecture diagram은 flow의 핵심 경계를
   포함하므로 유지하고, 실제 flow가 달라져 도식이 부정확해질 때만
   `bluetape-diagram` 절차로 SVG/PNG 쌍을 갱신한다.

## 실패 모드와 복구

| 실패 모드 | 탐지 증거 | 대응 |
|---|---|---|
| 개발선 alias가 다른 버전 또는 404를 선택함 | dependency graph/metadata와 requested coordinate 불일치 | 코드 구현 전에 개발선 preflight에서 중단하고 alias·timestamp를 재검증 |
| stable platform이 개발선 adapter와 섞임 | `dependencyInsight`에서 `2.1.0`/`2.2.0-SNAPSHOT` selected edge가 혼재 | module BOM을 명시하고 허용된 selected version 집합을 graph assertion으로 고정 |
| missing/unknown context가 default database로 흐름 | transaction test가 400/controlled error 대신 성공 | context resolver와 registry exact lookup을 수정하고 no-fallback 회귀 테스트 실행 |
| borrowed close가 caller pool을 닫음 | close 뒤 shared registry가 disposed 상태 | ownership flag를 producer 계약대로 사용하고 borrowed lifecycle 테스트를 분리 |
| owned close/assembly 실패가 Exposed manager 또는 pool을 남김 | `isDisposed`, lookup-after-close, suppressed failure 결과 | non-cancellable cleanup과 reverse-order close를 검증하고 startup bean 경계 수정 |
| Flow/transaction cancellation 뒤 connection이 반환되지 않음 | timeout, 후속 transaction acquire 실패, child job 잔존 | `cancelAndJoin` 및 bounded timeout 후 pool 재사용을 확인하고 테스트를 독립 실행 |
| JDBC counterpart와 semantics가 어긋남 | README 표/링크 또는 A/B fixture 결과 불일치 | #285의 JDBC 표와 exact lookup/ownership 용어를 맞춘다 |

변경을 되돌릴 때는 version catalog/alias → configuration bean → executor →
tests/README 순서로 원복한다. Oracle 지원이나 새 production adapter를 이
consumer PR에서 우회 구현하지 않는다.

## 호환성과 비목표

- production `TenantR2dbcResourceRegistry`의 API/ABI와 #1006의 lifecycle 계약은
  변경하지 않는다.
- 기존 HTTP endpoint, `X-TENANT-ID` 형식, actor fixture, Spring routing factory
  class와 primary bean은 유지하되, default tenant fallback semantics는 제거한다.
  context 없는 `ConnectionFactory.create()`는 controlled failure가 되어야 한다.
- Ktor adapter 구현, 인증·인가, dynamic tenant onboarding, Oracle, benchmark는
  범위 밖이다.
- `R2dbcConnectionFactoryRegistry`를 복제하거나 Exposed global default database를
  등록하지 않는다.
- 영문·한국어 README의 정책·명령·링크를 서로 일치시킨다.

## 완료 기준과 검증 명령

- [ ] 개발선 dependency graph가 `bluetape4k-exposed-tenant-r2dbc:2.2.0-SNAPSHOT`
      요청과 실제 timestamp를 일치시킨다.
- [ ] H2 R2DBC targeted tests가 A/B routing, missing/unknown fail-closed,
      borrowed/owned lifecycle, close/cancellation cleanup을 통과한다.
- [ ] `TenantRoutingConnectionFactoryTest`가 context 없는 `create()`를 default
      tenant로 성공시키지 않고 실패시키며, Spring context close가
      `closeSuspending()` 완료와 pool disposal을 확인한다.
- [ ] PostgreSQL consumer contract test가 같은 explicit database selection을
      증명한다. Docker/Colima 실패는 기능 실패와 환경 상태를 분리해 기록한다.
- [ ] 두 locale README가 JDBC counterpart와 상호 링크되고 정책 표가 parity다.
- [ ] `git diff --check`, dependency insight, module compile/test와 exact-head CI
      증거가 보존된다.

계획 단계에서 실행 순서는 다음으로 고정한다.

```bash
./gradlew :04-connection-factory-per-tenant-spring-webflux:compileKotlin --no-daemon --console=plain
./gradlew :04-connection-factory-per-tenant-spring-webflux:test -PuseDB=H2 --no-daemon --console=plain
./gradlew :04-connection-factory-per-tenant-spring-webflux:test -PuseDB=POSTGRESQL --no-daemon --console=plain
git diff --check
```

PostgreSQL 및 published-coordinate 검증은 해당 test task와 CI에서 H2와
동시에 실행하지 않고 순차적으로 수행한다. 이 문서는 명세와 구현 계획이
승인되기 전 코드 수정을 허용하지 않는다.
