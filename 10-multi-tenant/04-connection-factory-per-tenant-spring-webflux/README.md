# 04-connection-factory-per-tenant-spring-webflux

[English](README.md) | [Korean](README.ko.md)

Spring WebFlux + Exposed R2DBC example that routes each tenant to a distinct
R2DBC `ConnectionFactory` and connection pool.

## Strategy

This module demonstrates **connection-factory-per-tenant** isolation:

- HTTP requests must include `X-TENANT-ID`.
- Supported tenants are `korean` and `english`.
- Each tenant uses a different H2 in-memory database URL.
- Spring R2DBC routes connections through `AbstractRoutingConnectionFactory`.
- `TenantR2dbcResourceRegistry.databaseFor(tenant)` selects the exact Exposed
  `R2dbcDatabase` before `suspendTransaction(db = databaseFor(tenant))` starts.
- Startup initialization reuses those tenant databases backed by the same
  registry-owned pools.
- Missing or unknown tenant context fails closed; there is no default datasource.

![Connection Factory Per Tenant architecture](../../docs/images/readme-diagrams/10-multi-tenant-04-connection-factory-per-tenant-architecture-01.png)

## When To Use

Choose this strategy when tenants need stronger operational separation than a
shared-schema model and the tenant set is bounded or explicitly provisioned.
Each tenant gets a separate pool, so connection count grows with tenant count.
This example uses a static, startup-provisioned registry; dynamic tenant
onboarding is intentionally outside its scope and should use a separate
provisioning/lifecycle component.

Compared with
[`03-multitenant-spring-webflux`](../03-multitenant-spring-webflux/README.md):

| Module | Isolation | Main tradeoff |
|---|---|---|
| `03` schema-per-tenant | Shared database, per-transaction schema switch | Fewer pools, but relies on connection schema state |
| `04` connection-factory-per-tenant | Separate R2DBC URL and pool per tenant | Clearer isolation, but more pools |

This module does not implement tenant authorization. Until issue #40 adds
Spring Security, any client that knows a valid tenant ID can select that tenant.

## Published consumer contract

The example consumes the published development line explicitly:

| Component | Coordinate |
|---|---|
| JetBrains Exposed | `org.jetbrains.exposed:exposed-bom:1.6.1` |
| Bluetape4k tenant R2DBC adapter | `io.github.bluetape4k.exposed:bluetape4k-exposed-tenant-r2dbc:2.2.0-SNAPSHOT` |

The adapter provides `TenantR2dbcResourceRegistry`. `createBorrowed` closes
Exposed database managers while leaving shared factories open; `createOwned`
also closes the input registry. Both paths use `closeSuspending()` so Spring
shutdown awaits the reactive cleanup signal.

## Configuration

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

HTTP requests fail closed:

| Header | Result |
|---|---|
| `X-TENANT-ID: korean` | Korean tenant pool |
| `X-TENANT-ID: english` | English tenant pool |
| missing, blank, malformed, unknown | `400 Bad Request` |

## Tenant Carrier

TenantIdResolver still owns header trimming, syntax validation, and the fixed
korean/english registry. After validation, TenantFilter creates the provider
TenantId and binds it with ReactorTenantContext.withTenant in the immutable
subscription Context; TenantRoutingConnectionFactory reads the same provider key
with currentOrNull(contextView).

There is no default tenant outside the mandatory HTTP-header path. A missing
Reactor lookup key produces `IllegalStateException`, and an unknown key is also
rejected by `setLenientFallback(false)`. The deterministic tests cover
interleaved subscriptions, nested derived contexts, cancellation, missing
context, and no context leakage.

The JDBC counterpart documents the same fail-closed policy in
[`05-database-per-tenant-spring-web`](https://github.com/bluetape4k/exposed-workshop/tree/develop/10-multi-tenant/05-database-per-tenant-spring-web)
([issue #285](https://github.com/bluetape4k/exposed-workshop/issues/285)).

## Run

```bash
./gradlew :04-connection-factory-per-tenant-spring-webflux:bootRun
```

```bash
curl -H "X-TENANT-ID: korean" http://localhost:8080/actors/2
curl -H "X-TENANT-ID: english" http://localhost:8080/actors/2
```

The same actor ID returns different tenant-specific fixture data.

## Verification

```bash
./gradlew :04-connection-factory-per-tenant-spring-webflux:compileKotlin --warning-mode all --console=plain
./gradlew :04-connection-factory-per-tenant-spring-webflux:test -PuseDB=H2 --no-daemon --console=plain
./gradlew :04-connection-factory-per-tenant-spring-webflux:test -PuseDB=POSTGRESQL \
  --tests '*PostgreSQLTenantR2dbcResourceContractTest' --no-daemon --console=plain
```

Root CI runs `./gradlew test`, so this H2-only module is covered by PR CI. It is
not added to container-heavy Nightly shards in this PR.
