package exposed.r2dbc.multitenant.connectionfactory.tenant

import io.bluetape4k.tenant.reactor.ReactorTenantContext
import io.r2dbc.spi.ConnectionFactory
import io.r2dbc.spi.ConnectionFactoryMetadata
import org.springframework.r2dbc.connection.lookup.AbstractRoutingConnectionFactory
import reactor.core.publisher.Mono

/**
 * Reactor context의 tenant ID를 읽어 Spring R2DBC connection factory를 라우팅합니다.
 */
class TenantRoutingConnectionFactory: AbstractRoutingConnectionFactory() {

    private var metadataConnectionFactory: ConnectionFactory? = null

    /** 기본 routing target을 설정하지 않고 Spring infrastructure에 driver metadata를 제공합니다. */
    fun setMetadataConnectionFactory(connectionFactory: ConnectionFactory) {
        metadataConnectionFactory = connectionFactory
    }

    override fun getMetadata(): ConnectionFactoryMetadata =
        checkNotNull(metadataConnectionFactory) {
            "Metadata ConnectionFactory must be configured before routing initialization"
        }.getMetadata()

    override fun determineCurrentLookupKey(): Mono<Any> =
        Mono.deferContextual { contextView ->
            ReactorTenantContext.currentOrNull(contextView)
                ?.value
                ?.let { Mono.just(it) }
                ?: Mono.error(IllegalStateException("Tenant context is required for an R2DBC connection"))
        }
}
