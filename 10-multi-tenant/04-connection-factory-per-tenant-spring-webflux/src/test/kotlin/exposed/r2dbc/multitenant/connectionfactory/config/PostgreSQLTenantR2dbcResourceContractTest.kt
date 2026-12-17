package exposed.r2dbc.multitenant.connectionfactory.config

import exposed.r2dbc.shared.tests.TestDB
import io.bluetape4k.assertions.shouldBeEqualTo
import io.bluetape4k.exposed.tenant.r2dbc.TenantR2dbcResourceRegistry
import io.bluetape4k.junit5.coroutines.runSuspendIO
import io.bluetape4k.r2dbc.pool.R2dbcConnectionFactoryRegistry
import io.r2dbc.spi.ConnectionFactories
import org.jetbrains.exposed.v1.core.vendors.PostgreSQLDialect
import org.jetbrains.exposed.v1.r2dbc.R2dbcDatabaseConfig
import org.junit.jupiter.api.Assumptions
import org.junit.jupiter.api.Test

class PostgreSQLTenantR2dbcResourceContractTest {

    @Test
    fun `postgresql consumer selects the same tenant registry contract`() = runSuspendIO {
        Assumptions.assumeTrue(
            System.getProperty("exposed.test.useDB")
                ?.split(',')
                ?.map(String::trim)
                ?.any { it.equals("POSTGRESQL", ignoreCase = true) } == true,
        )

        val factory = ConnectionFactories.get(TestDB.POSTGRESQL.connection())
        val factories = R2dbcConnectionFactoryRegistry.borrowed(
            mapOf(
                "korean" to factory,
                "english" to factory,
            ),
        )
        val registry = TenantR2dbcResourceRegistry.createBorrowed(factories) {
            R2dbcDatabaseConfig { explicitDialect = PostgreSQLDialect() }.build()
        }

        try {
            registry.configuredTenants shouldBeEqualTo setOf("korean", "english")
            registry.databaseFor("korean")
            registry.databaseFor("english")
        } finally {
            registry.closeSuspending()
        }
    }
}
