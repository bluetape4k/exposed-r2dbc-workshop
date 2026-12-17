package exposed.r2dbc.multitenant.connectionfactory.tenant

import exposed.r2dbc.multitenant.connectionfactory.AbstractMultitenantTest
import io.bluetape4k.assertions.assertFailsWith
import io.bluetape4k.junit5.coroutines.runSuspendIO
import io.bluetape4k.tenant.TenantId
import io.bluetape4k.tenant.reactor.ReactorTenantContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withContext
import kotlinx.coroutines.reactor.ReactorContext
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import reactor.util.context.Context

class TenantTransactionExecutorTest(
    @param:Autowired private val transactionExecutor: TenantTransactionExecutor,
): AbstractMultitenantTest() {

    @Test
    fun `missing reactor tenant fails before opening a transaction`() = runSuspendIO {
        assertFailsWith<IllegalStateException> {
            transactionExecutor.execute {
                error("statement must not run without tenant context")
            }
        }
    }

    @Test
    fun `unknown reactor tenant fails without default fallback`() = runSuspendIO {
        assertFailsWith<IllegalArgumentException> {
            withContext(
                ReactorContext(
                    ReactorTenantContext.withTenant(Context.empty(), TenantId("unknown")),
                ),
            ) {
                transactionExecutor.execute {
                    error("statement must not run for an unknown tenant")
                }
            }
        }
    }

    @Test
    fun `cancellation exception propagates from transaction block`() = runSuspendIO {
        assertFailsWith<CancellationException> {
            withContext(
                ReactorContext(
                    ReactorTenantContext.withTenant(
                        Context.empty(),
                        TenantId(Tenants.Tenant.KOREAN.id),
                    ),
                ),
            ) {
                transactionExecutor.execute {
                    throw CancellationException("test cancellation")
                }
            }
        }
    }
}
