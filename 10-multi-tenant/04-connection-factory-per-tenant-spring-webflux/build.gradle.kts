plugins {
    alias(libs.plugins.exposed)
    kotlin("plugin.spring")
    alias(libs.plugins.spring.boot)
    alias(libs.plugins.graalvm.native)
}

exposed {
    migrations {
        tablesPackage = "exposed.r2dbc.multitenant.connectionfactory"
        databaseUrl = "jdbc:h2:mem:10-multi-tenant-04-connection-factory-per-tenant-spring-webflux-migrations;DB_CLOSE_DELAY=-1;MODE=PostgreSQL"
        databaseUser = "sa"
        databasePassword = ""
    }
}


springBoot {
    mainClass.set("exposed.r2dbc.multitenant.connectionfactory.ConnectionFactoryTenantAppKt")

    buildInfo {
        properties {
            additional.put("name", "Connection-factory-per-tenant WebFlux Example")
            additional.put("description", "Spring WebFlux + Exposed R2DBC connection-factory-per-tenant example")
            version = "1.0.0"
            additional.put("java.version", JavaVersion.current())
        }
    }
}

configurations {
    testImplementation.get().extendsFrom(compileOnly.get(), runtimeOnly.get())
}

dependencies {

    implementation(project(":exposed-r2dbc-shared"))

    // 소비자 계약: Exposed 1.6.1과 published tenant R2DBC adapter.
    implementation(enforcedPlatform(libs.jetbrains.exposed.bom.consumer))
    implementation(enforcedPlatform(libs.bluetape4k.exposed.bom.snapshot))
    implementation(libs.bluetape4k.exposed.tenant.r2dbc.snapshot)

    // Exposed
    implementation(libs.jetbrains.exposed.r2dbc)
    implementation(libs.jetbrains.exposed.java.time)
    implementation(libs.jetbrains.exposed.migration.r2dbc)

    // bluetape4k
    implementation(libs.bluetape4k.r2dbc.snapshot)
    implementation(libs.bluetape4k.tenant)
    implementation(libs.bluetape4k.tenant.reactor)
    implementation(libs.exposed.r2dbc)
    testImplementation(libs.bluetape4k.junit5)

    // R2DBC Drivers
    runtimeOnly(libs.h2.v2)

    implementation(libs.r2dbc.spi)
    implementation(libs.r2dbc.pool)
    implementation(libs.r2dbc.h2)

    // Spring Boot WebFlux 의존성
    implementation("org.springframework.boot:spring-boot-autoconfigure")
    annotationProcessor("org.springframework.boot:spring-boot-autoconfigure-processor")
    annotationProcessor("org.springframework.boot:spring-boot-configuration-processor")
    runtimeOnly("org.springframework.boot:spring-boot-devtools")

    implementation("org.springframework.boot:spring-boot-starter-actuator")
    implementation("org.springframework.boot:spring-boot-starter-aspectj")
    implementation("org.springframework.boot:spring-boot-starter-data-r2dbc")
    implementation("org.springframework.boot:spring-boot-starter-validation")
    implementation("org.springframework.boot:spring-boot-starter-webflux")

    testImplementation(libs.bluetape4k.spring.boot.core)
    testImplementation("org.springframework.boot:spring-boot-webtestclient")
    testImplementation("org.springframework.boot:spring-boot-starter-test") {
        exclude(group = "junit", module = "junit")
        exclude(group = "org.junit.vintage", module = "junit-vintage-engine")
        exclude(module = "mockito-core")
    }

    // Redis 의존성 Cache
    runtimeOnly(libs.lettuce.core)
    runtimeOnly(libs.commons.pool2)

    // Codecs
    runtimeOnly(libs.fory.kotlin)
    runtimeOnly(libs.kryo)

    // Compressor
    runtimeOnly(libs.lz4.java)
    runtimeOnly(libs.snappy.java)
    runtimeOnly(libs.zstd.jni)

    // 코루틴 지원 의존성
    implementation(libs.bluetape4k.coroutines)
    implementation(libs.kotlinx.coroutines.reactor)
    testImplementation(libs.kotlinx.coroutines.test)

    // Reactor context 연동 의존성
    implementation(libs.reactor.netty)
    implementation(libs.reactor.kotlin.extensions)
    testImplementation(libs.reactor.test)

}
