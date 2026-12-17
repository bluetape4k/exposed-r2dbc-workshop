package exposed.r2dbc.multitenant.connectionfactory.config

import exposed.r2dbc.multitenant.connectionfactory.tenant.Tenants.Tenant
import exposed.r2dbc.shared.config.h2ConnectionFactoryOptions
import io.bluetape4k.exposed.tenant.r2dbc.TenantR2dbcResourceRegistry
import io.bluetape4k.junit5.coroutines.runSuspendIO
import io.bluetape4k.r2dbc.pool.R2dbcConnectionFactoryRegistry
import io.bluetape4k.r2dbc.pool.connectionPoolOf
import io.r2dbc.pool.ConnectionPool
import org.jetbrains.exposed.v1.core.vendors.H2Dialect
import org.jetbrains.exposed.v1.r2dbc.R2dbcDatabaseConfig
import org.springframework.boot.test.context.TestConfiguration
import org.junit.jupiter.api.Test
import org.springframework.context.annotation.AnnotationConfigApplicationContext
import org.springframework.context.annotation.Bean
import java.time.Duration

class ConnectionFactoryTenantLifecycleTest {

    @Test
    fun `spring destroy waits for tenant registry close and disposes owned pools`() = runSuspendIO {
        val korean = testPool("spring_lifecycle_korean")
        val english = testPool("spring_lifecycle_english")
        val connectionFactories = R2dbcConnectionFactoryRegistry.owned(
            mapOf(
                Tenant.KOREAN to korean,
                Tenant.ENGLISH to english,
            ),
        )
        RegistryLifecycleHolder.registry = TenantR2dbcResourceRegistry.createOwned(connectionFactories) {
            R2dbcDatabaseConfig { explicitDialect = H2Dialect() }.build()
        }

        AnnotationConfigApplicationContext(RegistryLifecycleConfiguration::class.java).use { context ->
            context.getBean(TenantR2dbcResourceLifecycle::class.java)
        }

        check(korean.isDisposed && english.isDisposed) {
            "Spring context close must await owned tenant pool disposal"
        }
    }

    private fun testPool(databaseName: String): ConnectionPool =
        connectionPoolOf(h2ConnectionFactoryOptions(databaseName)) {
            maxSize = 1
            initialSize = 0
            minIdle = 0
            maxCreateConnectionTime = Duration.ofSeconds(5)
            maxAcquireTime = Duration.ofSeconds(3)
        }
}

private object RegistryLifecycleHolder {
    lateinit var registry: TenantR2dbcResourceRegistry<Tenant>
}

@TestConfiguration(proxyBeanMethods = false)
private class RegistryLifecycleConfiguration {

    @Bean(destroyMethod = "")
    fun tenantR2dbcResourceLifecycle(): TenantR2dbcResourceLifecycle =
        TenantR2dbcResourceLifecycle(RegistryLifecycleHolder.registry)
}
