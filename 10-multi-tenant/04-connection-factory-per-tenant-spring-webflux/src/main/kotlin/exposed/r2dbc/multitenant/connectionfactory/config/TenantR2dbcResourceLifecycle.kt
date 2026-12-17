package exposed.r2dbc.multitenant.connectionfactory.config

import io.bluetape4k.exposed.tenant.r2dbc.TenantR2dbcResourceRegistry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.springframework.beans.factory.DisposableBean
import kotlin.time.Duration.Companion.seconds

/**
 * tenant-owned Exposed R2DBC registry를 위한 Spring destruction adapter입니다.
 *
 * [TenantR2dbcResourceRegistry.closeSuspending]가 database manager와 pool의
 * 정리 순서를 보장하고 reactive close signal을 기다립니다. Spring context
 * shutdown에서 [destroy]가 호출되므로 fire-and-forget 정리가 bean lifecycle
 * 밖으로 남지 않습니다.
 */
class TenantR2dbcResourceLifecycle(
    private val registry: TenantR2dbcResourceRegistry<*>,
): DisposableBean {

    override fun destroy() {
        runBlocking(Dispatchers.IO) {
            withTimeout(30.seconds) {
                registry.closeSuspending()
            }
        }
    }
}
