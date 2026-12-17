package exposed.r2dbc.multitenant.connectionfactory.config

import io.bluetape4k.assertions.shouldContain
import org.junit.jupiter.api.Test
import java.nio.file.Files
import java.nio.file.Path

class TenantPolicyDocumentationTest {

    @Test
    fun `english and korean readmes document the same r2dbc and jdbc policy boundary`() {
        val module = generateSequence(Path.of(System.getProperty("user.dir"))) { it.parent }
            .map { it.resolve("10-multi-tenant/04-connection-factory-per-tenant-spring-webflux") }
            .first { Files.isDirectory(it) }
        val english = Files.readString(module.resolve("README.md"))
        val korean = Files.readString(module.resolve("README.ko.md"))

        listOf(english, korean).forEach { readme ->
            readme shouldContain "org.jetbrains.exposed:exposed-bom:1.6.1"
            readme shouldContain "io.github.bluetape4k.exposed:bluetape4k-exposed-tenant-r2dbc:2.2.0-SNAPSHOT"
            readme shouldContain "TenantR2dbcResourceRegistry.databaseFor"
            readme shouldContain "suspendTransaction" + "(db = databaseFor(tenant))"
            readme shouldContain "closeSuspending()"
            readme shouldContain "https://github.com/bluetape4k/exposed-workshop/issues/285"
            readme shouldContain "05-database-per-tenant-spring-web"
            readme shouldContain "-PuseDB=H2"
            readme shouldContain "PostgreSQLTenantR2dbcResourceContractTest"
        }

        english shouldContain "no default datasource"
        english shouldContain "R2DBC"
        korean shouldContain "기본 datasource가 없습니다"
        korean shouldContain "기본 tenant가 없습니다"
        korean shouldContain "JDBC 대응 예제"
    }
}
