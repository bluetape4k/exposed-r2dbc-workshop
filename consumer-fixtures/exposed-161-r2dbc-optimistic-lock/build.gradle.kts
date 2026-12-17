import org.gradle.api.artifacts.result.ResolvedDependencyResult
import org.jetbrains.kotlin.gradle.tasks.KotlinJvmCompile

plugins {
    id("org.jetbrains.kotlin.jvm")
}

group = "consumer.fixture"
version = "1.0.0"

val bluetape4kSnapshotVersion = providers.gradleProperty("bluetape4kSnapshotVersion").orElse("2.2.0-SNAPSHOT")
val exposedVersion = "1.6.1"

java {
    toolchain {
        languageVersion.set(JavaLanguageVersion.of(25))
    }
}

kotlin {
    jvmToolchain(25)
}

dependencies {
    implementation(platform("io.github.bluetape4k:bluetape4k-dependencies:${bluetape4kSnapshotVersion.get()}"))
    implementation(platform("io.github.bluetape4k.exposed:bluetape4k-exposed-bom:${bluetape4kSnapshotVersion.get()}"))
    implementation(platform("org.jetbrains.exposed:exposed-bom:$exposedVersion"))
    implementation("org.jetbrains.exposed:exposed-core")
    implementation("org.jetbrains.exposed:exposed-r2dbc")
    // The current published R2DBC artifact still exposes its legacy JDBC DAO bridge.
    // Keep this R2DBC-only consumer fail-closed until the producer boundary is repaired.
    implementation("io.github.bluetape4k.exposed:bluetape4k-exposed-r2dbc") {
        exclude(group = "io.github.bluetape4k.exposed", module = "bluetape4k-exposed-dao")
        exclude(group = "org.jetbrains.exposed", module = "exposed-dao")
        exclude(group = "org.jetbrains.exposed", module = "exposed-jdbc")
    }
    runtimeOnly("io.r2dbc:r2dbc-h2:1.1.0.RELEASE")
    testRuntimeOnly("org.postgresql:r2dbc-postgresql:1.1.1.RELEASE")
    testImplementation("io.r2dbc:r2dbc-pool:1.0.2.RELEASE")

    testImplementation("io.github.bluetape4k:bluetape4k-assertions")
    testImplementation("io.github.bluetape4k:bluetape4k-junit5")
    testImplementation(kotlin("test"))
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test")
}

tasks.withType<Test>().configureEach {
    useJUnitPlatform()
}

tasks.withType<KotlinJvmCompile>().configureEach {
    compilerOptions.jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_25)
}

val assertPublishedGraph = tasks.register("assertPublishedGraph") {
    description = "Checks the published Exposed 1.6.1 R2DBC optimistic-lock consumer graph."
    group = "verification"
    doLast {
        val runtimeClasspath = configurations.testRuntimeClasspath.get()
        val resolution = runtimeClasspath.incoming.resolutionResult
        val components = resolution
            .allComponents
            .mapNotNull { component ->
                component.moduleVersion?.let { module ->
                    "${module.group}:${module.name}:${module.version}"
                }
            }
            .toSet()

        val directComponents = resolution.root.dependencies
            .filterIsInstance<ResolvedDependencyResult>()
            .mapNotNull { dependency ->
                dependency.selected.moduleVersion?.let { module ->
                    "${module.group}:${module.name}:${module.version}"
                }
            }
            .toSet()

        fun selected(group: String, name: String): String {
            val matches = components.filter { coordinate ->
                coordinate.startsWith("$group:$name:")
            }
            require(matches.size == 1) {
                "Expected exactly one selected $group:$name, got $matches"
            }
            return matches.single()
        }

        val expectedSnapshot = bluetape4kSnapshotVersion.get()
        val required = listOf(
            selected("io.github.bluetape4k", "bluetape4k-dependencies"),
            selected("org.jetbrains.exposed", "exposed-core"),
            selected("org.jetbrains.exposed", "exposed-r2dbc"),
            selected("io.github.bluetape4k.exposed", "bluetape4k-exposed-core"),
            selected("io.github.bluetape4k.exposed", "bluetape4k-exposed-r2dbc"),
            selected("io.r2dbc", "r2dbc-h2"),
        )
        require("io.github.bluetape4k:bluetape4k-dependencies:$expectedSnapshot" in required)
        require("org.jetbrains.exposed:exposed-core:$exposedVersion" in required)
        require("org.jetbrains.exposed:exposed-r2dbc:$exposedVersion" in required)
        require("io.r2dbc:r2dbc-h2:1.1.0.RELEASE" in required)
        require("io.github.bluetape4k.exposed:bluetape4k-exposed-core:$expectedSnapshot" in required)
        require("io.github.bluetape4k.exposed:bluetape4k-exposed-r2dbc:$expectedSnapshot" in required)

        val forbiddenPrefixes = listOf(
            "org.jetbrains.exposed:exposed-jdbc:",
            "org.jetbrains.exposed:exposed-migration-r2dbc:",
            "org.jetbrains.exposed:exposed-migration-jdbc:",
            "io.github.bluetape4k.exposed:bluetape4k-exposed-jdbc:",
            "io.github.bluetape4k.exposed:bluetape4k-exposed-jdbc-tests:",
            "org.postgresql:postgresql:",
            "com.mysql:mysql-connector-j:",
            "org.mariadb.jdbc:mariadb-java-client:",
            "com.microsoft.sqlserver:mssql-jdbc:",
            "com.oracle.database.jdbc:ojdbc11:",
        )
        val forbidden = components.filter { coordinate ->
            forbiddenPrefixes.any(coordinate::startsWith)
        }
        require(forbidden.isEmpty()) { "Forbidden consumer graph components: $forbidden" }

        val localComponents = components.filter { it.startsWith("consumer.fixture:") }
        require(localComponents == listOf("consumer.fixture:bluetape4k-exposed-r2dbc-optimistic-lock-consumer:1.0.0")) {
            "Unexpected local project artifacts: $localComponents"
        }

        require(directComponents.none { it.startsWith("com.h2database:h2:") }) {
            "H2 must not be declared directly: $directComponents"
        }
        val r2dbcH2 = resolution.allComponents.single { component ->
            component.moduleVersion?.group == "io.r2dbc" && component.moduleVersion?.name == "r2dbc-h2"
        }
        val r2dbcH2Dependencies = r2dbcH2.dependencies
            .filterIsInstance<ResolvedDependencyResult>()
            .mapNotNull { dependency ->
                dependency.selected.moduleVersion?.let { module ->
                    "${module.group}:${module.name}:${module.version}"
                }
            }
            .toSet()
        require(r2dbcH2Dependencies.any { it.startsWith("com.h2database:h2:") }) {
            "The R2DBC H2 driver must own its embedded H2 engine dependency: $r2dbcH2Dependencies"
        }

        println("BLUETAPE_SNAPSHOT_REQUESTED=$expectedSnapshot")
        println("R2DBC_OPTIMISTIC_DIRECT=${directComponents.sorted().joinToString(",")}")
        println("R2DBC_OPTIMISTIC_R2DBC_H2_DEPS=${r2dbcH2Dependencies.sorted().joinToString(",")}")
        println("R2DBC_OPTIMISTIC_REQUIRED=${required.sorted().joinToString(",")}")
        println("R2DBC_OPTIMISTIC_FORBIDDEN=$forbidden")
        println("R2DBC_OPTIMISTIC_GRAPH_SIZE=${components.size}")
    }
}
