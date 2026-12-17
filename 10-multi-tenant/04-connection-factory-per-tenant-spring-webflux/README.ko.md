# 04-connection-factory-per-tenant-spring-webflux

[English](README.md) | [한국어](README.ko.md)

Spring WebFlux + Exposed R2DBC 예제로, 테넌트마다 별도의 R2DBC
`ConnectionFactory`와 connection pool을 사용합니다.

## 전략

이 모듈은 **connection-factory-per-tenant** 격리를 보여줍니다.

- HTTP 요청은 `X-TENANT-ID`를 반드시 포함해야 합니다.
- 지원 테넌트는 `korean`, `english`입니다.
- 각 테넌트는 서로 다른 H2 in-memory database URL을 사용합니다.
- Spring R2DBC는 `AbstractRoutingConnectionFactory`로 연결을 라우팅합니다.
- `TenantR2dbcResourceRegistry.databaseFor(tenant)`가 정확한 Exposed
  `R2dbcDatabase`를 선택한 뒤 `suspendTransaction(db = databaseFor(tenant))`를
  시작합니다.
- 시작 시 초기화도 registry가 소유한 같은 tenant pool의 database를 재사용합니다.
- tenant context가 없거나 알 수 없으면 fail closed하며 기본 datasource가 없습니다.

![Connection Factory Per Tenant architecture](../../docs/images/readme-diagrams/10-multi-tenant-04-connection-factory-per-tenant-architecture-01.png)

## 선택 기준

공유 schema 방식보다 더 강한 운영 격리가 필요하고, 테넌트 수가 제한적이거나
명시적으로 provision되는 경우에 이 전략을 선택합니다. 테넌트마다 pool이
생기므로 전체 connection 수는 테넌트 수에 비례합니다.
이 예제의 registry는 시작 시 구성되는 정적 기준 데이터입니다. 실행 중 tenant를
동적으로 onboarding하는 흐름은 범위 밖이며, 별도의 provisioning/lifecycle
컴포넌트로 분리해야 합니다.

[`03-multitenant-spring-webflux`](../03-multitenant-spring-webflux/README.ko.md)와
비교하면 다음과 같습니다.

| 모듈 | 격리 방식 | 주요 tradeoff |
|---|---|---|
| `03` schema-per-tenant | 공유 DB, 트랜잭션마다 schema 전환 | pool 수가 적지만 connection schema state에 의존 |
| `04` connection-factory-per-tenant | tenant별 R2DBC URL과 pool | 격리가 명확하지만 pool 수 증가 |

이 모듈은 tenant authorization을 구현하지 않습니다. issue #40에서 Spring
Security가 추가되기 전까지는 유효한 tenant ID를 아는 client가 해당 tenant를
선택할 수 있습니다.

## 배포 좌표 소비 계약

이 예제는 다음 개발 버전을 명시적으로 소비합니다.

| 구성 요소 | 좌표 |
|---|---|
| JetBrains Exposed | `org.jetbrains.exposed:exposed-bom:1.6.1` |
| Bluetape4k tenant R2DBC adapter | `io.github.bluetape4k.exposed:bluetape4k-exposed-tenant-r2dbc:2.2.0-SNAPSHOT` |

adapter가 `TenantR2dbcResourceRegistry`를 제공합니다. `createBorrowed`는
공유 factory를 열어 둔 채 Exposed database manager만 닫고, `createOwned`는
입력 registry까지 닫습니다. 두 경로 모두 `closeSuspending()`을 사용하므로
Spring 종료 시 reactive 정리 신호가 완료될 때까지 기다립니다.

## 설정

```yaml
app:
  tenants:
    definitions:
      korean:
        url: r2dbc:h2:mem:///tenant_cf_korean;DB_CLOSE_DELAY=-1;DB_CLOSE_ON_EXIT=FALSE
      english:
        url: r2dbc:h2:mem:///tenant_cf_english;DB_CLOSE_DELAY=-1;DB_CLOSE_ON_EXIT=FALSE
  r2dbc:
    pool:
      max-size: 8
      initial-size: 1
      min-idle: 1
      max-idle-time: 10m
      max-life-time: 30m
      max-create-connection-time: 10s
      max-acquire-time: 3s
      acquire-retry: 3
      background-eviction-interval: 1m
```

HTTP 요청은 fail closed 방식입니다.

| Header | 결과 |
|---|---|
| `X-TENANT-ID: korean` | Korean tenant pool |
| `X-TENANT-ID: english` | English tenant pool |
| 없음, 공백, malformed, unknown | `400 Bad Request` |

## Tenant carrier

TenantIdResolver가 header trim, 형식 검증, 고정된 korean/english registry를
계속 담당합니다. 검증이 끝나면 TenantFilter가 provider TenantId를 만들고
ReactorTenantContext.withTenant로 immutable subscription Context에 binding합니다.
TenantRoutingConnectionFactory는 같은 provider key를 currentOrNull(contextView)로
읽습니다.

필수 HTTP header 경로 밖에는 기본 tenant가 없습니다. Reactor lookup key가
없으면 `IllegalStateException`이 발생하고, 알 수 없는 key도
`setLenientFallback(false)` 때문에 거부됩니다. 결정론적 테스트는 interleaved
subscription, nested derived context, cancellation, context 없음, 외부 context
오염 방지를 함께 검증합니다.

JDBC 대응 예제는 같은 fail-closed 정책을
[`05-database-per-tenant-spring-web`](https://github.com/bluetape4k/exposed-workshop/tree/develop/10-multi-tenant/05-database-per-tenant-spring-web)와
[issue #285](https://github.com/bluetape4k/exposed-workshop/issues/285)에서
설명합니다.

## 실행

```bash
./gradlew :04-connection-factory-per-tenant-spring-webflux:bootRun
```

```bash
curl -H "X-TENANT-ID: korean" http://localhost:8080/actors/2
curl -H "X-TENANT-ID: english" http://localhost:8080/actors/2
```

같은 actor ID가 tenant별 fixture 값을 다르게 반환합니다.

## 검증

```bash
./gradlew :04-connection-factory-per-tenant-spring-webflux:compileKotlin --warning-mode all --console=plain
./gradlew :04-connection-factory-per-tenant-spring-webflux:test -PuseDB=H2 --no-daemon --console=plain
./gradlew :04-connection-factory-per-tenant-spring-webflux:test -PuseDB=POSTGRESQL \
  --tests '*PostgreSQLTenantR2dbcResourceContractTest' --no-daemon --console=plain
```

Root CI가 `./gradlew test`를 실행하므로 이 H2-only 모듈은 PR CI에 포함됩니다.
이 PR에서는 container-heavy Nightly shard에 추가하지 않습니다.
