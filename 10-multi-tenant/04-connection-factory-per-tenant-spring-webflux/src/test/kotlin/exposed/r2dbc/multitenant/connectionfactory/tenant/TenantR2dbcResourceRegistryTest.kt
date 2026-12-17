package exposed.r2dbc.multitenant.connectionfactory.tenant

import io.bluetape4k.assertions.assertFailsWith
import io.bluetape4k.assertions.shouldBeEqualTo
import io.bluetape4k.assertions.shouldNotBeSameInstanceAs
import io.bluetape4k.exposed.tenant.r2dbc.TenantR2dbcResourceRegistry
import io.bluetape4k.junit5.coroutines.runSuspendIO
import io.bluetape4k.r2dbc.pool.connectionPoolOf
import io.bluetape4k.r2dbc.pool.R2dbcConnectionFactoryRegistry
import io.r2dbc.spi.ConnectionFactories
import exposed.r2dbc.shared.config.h2ConnectionFactoryOptions
import io.r2dbc.pool.ConnectionPool
import org.jetbrains.exposed.v1.core.vendors.H2Dialect
import org.jetbrains.exposed.v1.r2dbc.R2dbcDatabaseConfig
import org.junit.jupiter.api.Test

class TenantR2dbcResourceRegistryTest {

    private enum class FixtureTenant {
        ALPHA,
        BETA,
        UNKNOWN,
    }

    @Test
    fun `borrowed registry exposes exact databases and preserves input ownership`() = runSuspendIO {
        val alphaFactory = ConnectionFactories.get("r2dbc:h2:mem:///issue249_alpha;DB_CLOSE_DELAY=-1;")
        val betaFactory = ConnectionFactories.get("r2dbc:h2:mem:///issue249_beta;DB_CLOSE_DELAY=-1;")
        val factories = R2dbcConnectionFactoryRegistry.borrowed(
            mapOf(
                FixtureTenant.ALPHA to alphaFactory,
                FixtureTenant.BETA to betaFactory,
            ),
        )
        val registry = TenantR2dbcResourceRegistry.createBorrowed(factories) {
            R2dbcDatabaseConfig { explicitDialect = H2Dialect() }.build()
        }

        try {
            registry.configuredTenants shouldBeEqualTo setOf(FixtureTenant.ALPHA, FixtureTenant.BETA)
            registry.databaseFor(FixtureTenant.ALPHA) shouldNotBeSameInstanceAs
                registry.databaseFor(FixtureTenant.BETA)
            assertFailsWith<io.bluetape4k.exposed.tenant.r2dbc.UnknownTenantR2dbcResourceException> {
                registry.databaseFor(FixtureTenant.UNKNOWN)
            }
        } finally {
            registry.closeSuspending()
        }

        factories.isDisposed shouldBeEqualTo false
        assertFailsWith<IllegalStateException> {
            registry.databaseFor(FixtureTenant.ALPHA)
        }
    }

    @Test
    fun `owned registry closes its input factories after database managers`() = runSuspendIO {
        val alphaFactory = ownedPool("issue249_owned_alpha")
        val betaFactory = ownedPool("issue249_owned_beta")
        val factories = R2dbcConnectionFactoryRegistry.owned(
            mapOf(
                FixtureTenant.ALPHA to alphaFactory,
                FixtureTenant.BETA to betaFactory,
            ),
        )
        val registry = TenantR2dbcResourceRegistry.createOwned(factories) {
            R2dbcDatabaseConfig { explicitDialect = H2Dialect() }.build()
        }

        registry.closeSuspending()
        registry.closeSuspending()
        alphaFactory.isDisposed shouldBeEqualTo true
        betaFactory.isDisposed shouldBeEqualTo true
    }

    private fun ownedPool(databaseName: String): ConnectionPool =
        connectionPoolOf(h2ConnectionFactoryOptions(databaseName)) {
            maxSize = 1
            initialSize = 0
            minIdle = 0
        }
}
