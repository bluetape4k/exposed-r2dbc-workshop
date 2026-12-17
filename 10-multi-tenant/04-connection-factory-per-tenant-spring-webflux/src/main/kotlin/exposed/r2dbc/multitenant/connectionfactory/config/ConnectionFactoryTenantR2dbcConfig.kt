package exposed.r2dbc.multitenant.connectionfactory.config

import exposed.r2dbc.multitenant.connectionfactory.tenant.TenantRoutingConnectionFactory
import exposed.r2dbc.multitenant.connectionfactory.tenant.Tenants
import exposed.r2dbc.multitenant.connectionfactory.tenant.Tenants.Tenant
import io.bluetape4k.exposed.tenant.r2dbc.TenantR2dbcResourceRegistry
import io.bluetape4k.r2dbc.pool.connectionFactoryOptionsOf
import io.bluetape4k.r2dbc.pool.connectionPoolOf
import io.bluetape4k.r2dbc.pool.R2dbcConnectionFactoryRegistry
import io.r2dbc.pool.ConnectionPool
import io.r2dbc.spi.ConnectionFactory
import io.r2dbc.spi.ConnectionFactoryOptions
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import org.jetbrains.exposed.v1.r2dbc.R2dbcDatabase
import org.jetbrains.exposed.v1.r2dbc.R2dbcDatabaseConfig
import org.springframework.beans.factory.annotation.Qualifier
import org.springframework.boot.context.properties.ConfigurationProperties
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.context.annotation.Primary
import java.time.Duration
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlin.time.Duration.Companion.seconds

/**
 * Configures tenant-owned R2DBC connection pools and Exposed databases.
 */
@Configuration
@EnableConfigurationProperties(
    TenantConnectionFactoryProperties::class,
    TenantConnectionPoolProperties::class,
)
class ConnectionFactoryTenantR2dbcConfig {

    /**
     * Provides the dispatcher convention used by the existing R2DBC workshop modules.
     */
    @Bean(destroyMethod = "")
    fun databaseCoroutineDispatcher(): CoroutineDispatcher = Dispatchers.IO

    /**
     * Creates the registry that owns one bounded [ConnectionPool] per tenant.
     */
    @Bean(destroyMethod = "")
    fun tenantConnectionFactoryRegistry(
        properties: TenantConnectionFactoryProperties,
        poolProperties: TenantConnectionPoolProperties,
    ): R2dbcConnectionFactoryRegistry<Tenant> {
        val pools = createTenantPools(
            tenants = Tenants.Tenant.entries,
            poolFactory = { tenant ->
                poolConfiguration(properties.definitionFor(tenant).url, poolProperties)
            },
            warmup = { pool -> pool.warmup().block(poolProperties.maxCreateConnectionTime) },
        )
        return R2dbcConnectionFactoryRegistry.owned(pools)
    }

    /**
     * 구성된 tenant마다 Exposed [R2dbcDatabase] manager를 하나씩 만듭니다.
     *
     * published registry가 database manager와 connection-factory registry를
     * 소유합니다. 종료는 [TenantR2dbcResourceLifecycle]에 위임하여 Spring
     * shutdown이 reactive close signal의 완료를 기다리게 합니다.
     */
    @Bean(destroyMethod = "")
    fun tenantR2dbcResourceRegistry(
        registry: R2dbcConnectionFactoryRegistry<Tenant>,
        properties: TenantConnectionFactoryProperties,
        databaseCoroutineDispatcher: CoroutineDispatcher,
    ): TenantR2dbcResourceRegistry<Tenant> = runBlocking(Dispatchers.IO) {
        withTimeout(30.seconds) {
            TenantR2dbcResourceRegistry.createOwned(registry) { tenant ->
                r2dbcConfig(
                    properties.definitionFor(tenant).url,
                    databaseCoroutineDispatcher,
                ).build()
            }
        }
    }

    /** tenant resource 정리를 기다리는 Spring destruction adapter입니다. */
    @Bean(destroyMethod = "")
    fun tenantR2dbcResourceLifecycle(
        registry: TenantR2dbcResourceRegistry<Tenant>,
    ): TenantR2dbcResourceLifecycle = TenantR2dbcResourceLifecycle(registry)

    /**
     * Exposes the routing connection factory as the primary Spring R2DBC factory.
     */
    @Bean
    @Primary
    fun tenantRoutingConnectionFactory(
        registry: R2dbcConnectionFactoryRegistry<Tenant>,
    ): ConnectionFactory {
        val routingConnectionFactory = TenantRoutingConnectionFactory()
        routingConnectionFactory.setTargetConnectionFactories(registry.routingMap(Tenant::id))
        routingConnectionFactory.setMetadataConnectionFactory(registry[Tenant.KOREAN])
        routingConnectionFactory.setLenientFallback(false)
        routingConnectionFactory.afterPropertiesSet()
        return routingConnectionFactory
    }

    /**
     * Exposed databases used only for startup initialization of each tenant DB.
     */
    @Bean("tenantInitializerDatabases")
    fun tenantInitializerDatabases(
        registry: TenantR2dbcResourceRegistry<Tenant>,
    ): Map<Tenant, R2dbcDatabase> =
        Tenants.Tenant.entries.associateWith { tenant ->
            registry.databaseFor(tenant)
        }

    private fun poolConfiguration(
        url: String,
        properties: TenantConnectionPoolProperties,
    ): ConnectionPool = connectionPoolOf(connectionFactoryOptionsOf(url)) {
        maxIdleTime = properties.maxIdleTime
        maxLifeTime = properties.maxLifeTime
        maxCreateConnectionTime = properties.maxCreateConnectionTime
        maxAcquireTime = properties.maxAcquireTime
        maxSize = properties.maxSize
        initialSize = properties.initialSize
        minIdle = properties.minIdle
        acquireRetry = properties.acquireRetry
        backgroundEvictionInterval = properties.backgroundEvictionInterval
    }

    private fun r2dbcConfig(
        url: String,
        dispatcher: CoroutineDispatcher,
    ): R2dbcDatabaseConfig.Builder =
        R2dbcDatabaseConfig {
            this.dispatcher = dispatcher
            this.connectionFactoryOptions = connectionFactoryOptionsOf(url)
    }
}

/**
 * tenant pool을 순서대로 만들고, startup 중간 실패 시 이미 만든 pool도 정리합니다.
 * cleanup 실패는 원래 startup 예외의 suppressed 예외로 보존합니다.
 */
internal fun <T : Any> createTenantPools(
    tenants: Iterable<T>,
    poolFactory: (T) -> ConnectionPool,
    warmup: (ConnectionPool) -> Unit,
): Map<T, ConnectionPool> {
    val pools = linkedMapOf<T, ConnectionPool>()
    try {
        tenants.forEach { tenant ->
            val pool = poolFactory(tenant)
            pools[tenant] = pool
            warmup(pool)
        }
        return pools
    } catch (failure: Throwable) {
        pools.values.forEach { pool ->
            runCatching { pool.dispose() }
                .onFailure { cleanupFailure -> failure.addSuppressed(cleanupFailure) }
        }
        throw failure
    }
}

/**
 * Tenant R2DBC connection definitions.
 */
@ConfigurationProperties(prefix = "app.tenants")
class TenantConnectionFactoryProperties {

    /** Tenant ID to R2DBC connection definition. */
    var definitions: MutableMap<String, TenantConnectionDefinition> = linkedMapOf()

    fun definitionFor(tenant: Tenant): TenantConnectionDefinition =
        definitions[tenant.id] ?: error("Missing R2DBC definition for tenant '${tenant.id}'")
}

/**
 * R2DBC URL for one tenant.
 */
class TenantConnectionDefinition {

    /** R2DBC URL used by this tenant. */
    lateinit var url: String
}

/**
 * Shared pool settings applied to every tenant-owned pool.
 */
@ConfigurationProperties(prefix = "app.r2dbc.pool")
class TenantConnectionPoolProperties {

    /** Maximum pooled connections per tenant. */
    var maxSize: Int = 8

    /** Eager connections per tenant. */
    var initialSize: Int = 1

    /** Minimum idle connections per tenant. */
    var minIdle: Int = 1

    /** Maximum connection idle time before eviction. */
    var maxIdleTime: Duration = Duration.ofMinutes(10)

    /** Maximum connection lifetime. */
    var maxLifeTime: Duration = Duration.ofMinutes(30)

    /** Maximum time allowed for creating a connection. */
    var maxCreateConnectionTime: Duration = Duration.ofSeconds(10)

    /** Maximum time allowed for acquiring a pooled connection. */
    var maxAcquireTime: Duration = Duration.ofSeconds(3)

    /** Retries when acquiring a pooled connection. */
    var acquireRetry: Int = 3

    /** Background eviction interval. */
    var backgroundEvictionInterval: Duration = Duration.ofMinutes(1)
}
