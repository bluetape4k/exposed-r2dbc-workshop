package exposed.r2dbc.multitenant.connectionfactory.config

import org.junit.jupiter.api.Test
import kotlin.test.assertNotNull

class TenantR2dbcResourceLifecycleContractTest {

    @Test
    fun `spring lifecycle adapter exposes a destroy hook for awaited close`() {
        val lifecycleType = Class.forName(
            "exposed.r2dbc.multitenant.connectionfactory.config.TenantR2dbcResourceLifecycle",
        )

        assertNotNull(lifecycleType.getDeclaredMethod("destroy"))
    }
}
