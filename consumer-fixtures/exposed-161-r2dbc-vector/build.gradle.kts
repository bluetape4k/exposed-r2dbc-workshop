import org.gradle.api.artifacts.result.ResolvedDependencyResult
import org.jetbrains.kotlin.gradle.tasks.KotlinJvmCompile

plugins {
    id("org.jetbrains.kotlin.jvm")
}

group = "consumer.fixture"
version = "1.0.0"

val bluetape4kSnapshotVersion = providers.gradleProperty("bluetape4kSnapshotVersion").orElse("2.2.0-SNAPSHOT")
val exposedVersion = "1.6.1"
val noOptInSourceSet = sourceSets.create("noOptIn") {
    kotlin.srcDir("src/no-opt-in/kotlin")
}

java {
    toolchain {
        languageVersion.set(JavaLanguageVersion.of(25))
    }
}

kotlin {
    jvmToolchain(25)
}

dependencies {
    implementation(platform("io.github.bluetape4k.exposed:bluetape4k-exposed-bom:${bluetape4kSnapshotVersion.get()}"))
    implementation(platform("org.jetbrains.exposed:exposed-bom:$exposedVersion"))
    implementation("org.jetbrains.exposed:exposed-core")
    implementation("org.jetbrains.exposed:exposed-r2dbc")
    implementation("io.github.bluetape4k.exposed:bluetape4k-exposed-mysql8")

    testImplementation("io.github.bluetape4k:bluetape4k-assertions:${bluetape4kSnapshotVersion.get()}")
    testImplementation("io.github.bluetape4k:bluetape4k-junit5:${bluetape4kSnapshotVersion.get()}")
    testImplementation(kotlin("test"))
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test")
    testImplementation("org.testcontainers:testcontainers:2.0.5") {
        exclude(group = "org.testcontainers", module = "testcontainers-jdbc")
    }
    testRuntimeOnly("io.asyncer:r2dbc-mysql:1.4.1")
}

configurations[noOptInSourceSet.implementationConfigurationName].extendsFrom(
    configurations.implementation.get(),
    configurations.testImplementation.get(),
)

tasks.named<KotlinJvmCompile>(noOptInSourceSet.getCompileTaskName("kotlin")) {
    source(noOptInSourceSet.kotlin)
    libraries.setFrom(noOptInSourceSet.compileClasspath)
    destinationDirectory.set(layout.buildDirectory.dir("classes/kotlin/noOptIn"))
    compilerOptions.jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_25)
}

tasks.withType<Test>().configureEach {
    useJUnitPlatform()
}

tasks.withType<KotlinJvmCompile>().configureEach {
    compilerOptions.jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_25)
}

val assertPublishedGraph = tasks.register("assertPublishedGraph") {
    description = "Checks the published Exposed 1.6.1 R2DBC Vector consumer graph."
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
            selected("org.jetbrains.exposed", "exposed-r2dbc"),
            selected("io.github.bluetape4k.exposed", "bluetape4k-exposed-mysql8"),
            selected("io.asyncer", "r2dbc-mysql"),
        )
        require("org.jetbrains.exposed:exposed-r2dbc:$exposedVersion" in required)
        require("io.github.bluetape4k.exposed:bluetape4k-exposed-mysql8:$expectedSnapshot" in required)
        require("io.asyncer:r2dbc-mysql:1.4.1" in required)

        val forbiddenPrefixes = listOf(
            "org.jetbrains.exposed:exposed-jdbc:",
            "org.jetbrains.exposed:exposed-migration-r2dbc:",
            "org.jetbrains.exposed:exposed-migration-jdbc:",
            "org.postgresql:postgresql:",
            "com.mysql:mysql-connector-j:",
            "org.mariadb.jdbc:mariadb-java-client:",
            "com.microsoft.sqlserver:mssql-jdbc:",
            "com.oracle.database.jdbc:ojdbc11:",
            "com.mysql:mysql-connector-j:",
            "io.github.bluetape4k.exposed:bluetape4k-exposed-jdbc:",
            "io.github.bluetape4k.exposed:bluetape4k-exposed-r2dbc-dao:",
            "org.testcontainers:testcontainers-jdbc:",
        )
        val forbidden = components.filter { coordinate ->
            forbiddenPrefixes.any(coordinate::startsWith)
        }
        require(forbidden.isEmpty()) { "Forbidden consumer graph components: $forbidden" }

        val localComponents = components.filter { it.startsWith("consumer.fixture:") }
        require(localComponents == listOf("consumer.fixture:bluetape4k-exposed-r2dbc-vector-consumer:1.0.0")) {
            "Unexpected local project artifacts: $localComponents"
        }

        println("BLUETAPE_SNAPSHOT_REQUESTED=$expectedSnapshot")
        println("R2DBC_VECTOR_DIRECT=${directComponents.sorted().joinToString(",")}")
        println("R2DBC_VECTOR_REQUIRED=${required.sorted().joinToString(",")}")
        println("R2DBC_VECTOR_FORBIDDEN=$forbidden")
        println("R2DBC_VECTOR_GRAPH_SIZE=${components.size}")
    }
}
