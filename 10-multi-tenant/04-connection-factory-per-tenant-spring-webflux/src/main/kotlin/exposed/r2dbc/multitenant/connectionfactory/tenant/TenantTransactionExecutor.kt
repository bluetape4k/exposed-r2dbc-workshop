package exposed.r2dbc.multitenant.connectionfactory.tenant

import io.bluetape4k.exposed.tenant.r2dbc.TenantR2dbcResourceRegistry
import io.bluetape4k.tenant.reactor.ReactorTenantContext
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.reactor.ReactorContext
import kotlinx.coroutines.reactor.awaitSingle
import kotlinx.coroutines.reactor.mono
import org.jetbrains.exposed.v1.r2dbc.transactions.suspendTransaction
import org.springframework.stereotype.Component
import reactor.core.publisher.Mono
import kotlin.coroutines.CoroutineContext

/**
 * Reactor context에서 선택한 정확한 tenant database로 request-path Exposed
 * 작업을 실행합니다. 기본 tenant fallback은 없습니다.
 */
@Component
class TenantTransactionExecutor(
    private val tenantResourceRegistry: TenantR2dbcResourceRegistry<Tenants.Tenant>,
) {

    /**
     * Reactor tenant context를 보존하고 transaction을 열기 전에 해당 Exposed
     * database를 선택하여 [statement]를 실행합니다.
     */
    suspend fun <T> execute(statement: suspend () -> T): T {
        val coroutineContext = currentCoroutineContext()
        val result = Mono.deferContextual<ResultBox<T>> { contextView ->
            val bridgedContext = coroutineContext.withReactorContext(ReactorContext(contextView))
            mono(bridgedContext) {
                val tenantId = ReactorTenantContext.currentOrNull(contextView)?.value
                    ?: error("Tenant context is required for an Exposed R2DBC transaction")
                val tenant = Tenants.getById(tenantId)
                suspendTransaction(db = tenantResourceRegistry.databaseFor(tenant)) {
                    ResultBox(statement())
                }
            }
        }.awaitSingle()
        return result.value
    }

    private fun CoroutineContext.withReactorContext(reactorContext: ReactorContext): CoroutineContext =
        minusKey(Job.Key).minusKey(ReactorContext.Key) + reactorContext

    private class ResultBox<T>(val value: T)
}
