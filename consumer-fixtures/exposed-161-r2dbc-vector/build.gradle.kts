import groovy.json.JsonOutput
import groovy.json.JsonSlurper
import org.gradle.api.artifacts.component.ComponentIdentifier
import org.gradle.api.artifacts.component.ModuleComponentIdentifier
import org.gradle.api.artifacts.component.ProjectComponentIdentifier
import org.gradle.api.artifacts.result.ResolvedDependencyResult
import org.gradle.api.artifacts.result.UnresolvedDependencyResult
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

fun ComponentIdentifier.toPublishedCoordinate(): String = when (this) {
    is ModuleComponentIdentifier -> "$group:$module:$version"
    is ProjectComponentIdentifier -> error("non-root project components are forbidden: $displayName")
    else -> error("unsupported component identifier: $displayName")
}

fun org.gradle.api.artifacts.result.ResolvedComponentResult.toEdgeFrom(): String = when (val id = id) {
    is ProjectComponentIdentifier -> {
        check(id.buildTreePath == project.buildTreePath && id.projectPath == project.path) {
            "non-root project components are forbidden: ${id.displayName}"
        }
        "consumer-root"
    }
    is ModuleComponentIdentifier -> id.toPublishedCoordinate()
    else -> error("unsupported dependency-edge source: ${id.displayName}")
}

tasks.register("writeResolvedGraph") {
    description = "Writes the approved published R2DBC Vector consumer dependency closure."
    group = "verification"
    doLast {
        val resolutionResult = configurations.testRuntimeClasspath.get().incoming.resolutionResult
        val componentCoordinates = resolutionResult.allComponents
            .map { component ->
                when (val id = component.id) {
                    is ProjectComponentIdentifier -> {
                        check(id.buildTreePath == project.buildTreePath && id.projectPath == project.path) {
                            "non-root project components are forbidden: ${id.displayName}"
                        }
                        null
                    }
                    is ModuleComponentIdentifier -> id.toPublishedCoordinate()
                    else -> error("unsupported component identifier: ${id.displayName}")
                }
            }
            .filterNotNull()
            .toSortedSet()
        val unresolved = resolutionResult.allDependencies.filterIsInstance<UnresolvedDependencyResult>()
        check(unresolved.isEmpty()) {
            "unresolved dependency edges: ${unresolved.map { it.requested.displayName }}"
        }
        val edges = resolutionResult.allDependencies
            .filterIsInstance<ResolvedDependencyResult>()
            .map { dependency ->
                val selected = dependency.selected.id as? ModuleComponentIdentifier
                    ?: error("unsupported dependency-edge target: ${dependency.selected.id.displayName}")
                JsonOutput.toJson(
                    listOf(
                        dependency.from.toEdgeFrom(),
                        dependency.requested.displayName,
                        selected.toPublishedCoordinate(),
                    ),
                )
            }
            .toSortedSet()
        val output = layout.buildDirectory.file("verification/resolved-dependency-graph.json").get().asFile
        output.parentFile.mkdirs()
        output.writeText(
            JsonOutput.prettyPrint(
                JsonOutput.toJson(
                    mapOf(
                        "schemaVersion" to 1,
                        "configuration" to "testRuntimeClasspath",
                        "coordinates" to componentCoordinates,
                        "edges" to edges,
                    ),
                ),
            ),
        )
        println("RESOLVED_GRAPH_WRITTEN:${output.absolutePath}")
    }
}

val assertPublishedGraph = tasks.register("assertPublishedGraph") {
    description = "Checks the published Exposed 1.6.1 R2DBC Vector consumer graph."
    group = "verification"
    doLast {
        val runtimeClasspath = configurations.testRuntimeClasspath.get()
        val resolution = runtimeClasspath.incoming.resolutionResult
        val components = resolution.allComponents
            .map { component ->
                when (val id = component.id) {
                    is ProjectComponentIdentifier -> {
                        check(id.buildTreePath == project.buildTreePath && id.projectPath == project.path) {
                            "non-root project components are forbidden: ${id.displayName}"
                        }
                        null
                    }
                    is ModuleComponentIdentifier -> id.toPublishedCoordinate()
                    else -> error("unsupported component identifier: ${id.displayName}")
                }
            }
            .filterNotNull()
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
            "io.r2dbc:r2dbc-pool:",
            "io.r2dbc:r2dbc-h2:",
            "org.postgresql:r2dbc-postgresql:",
            "org.mariadb:r2dbc-mariadb:",
            "io.github.bluetape4k.exposed:bluetape4k-exposed-jdbc:",
            "io.github.bluetape4k.exposed:bluetape4k-exposed-r2dbc-dao:",
            "org.testcontainers:testcontainers-jdbc:",
        )
        val forbidden = components.filter { coordinate ->
            forbiddenPrefixes.any(coordinate::startsWith)
        }
        require(forbidden.isEmpty()) { "Forbidden consumer graph components: $forbidden" }

        val unresolved = resolution.allDependencies.filterIsInstance<UnresolvedDependencyResult>()
        require(unresolved.isEmpty()) {
            "unresolved dependency edges: ${unresolved.map { it.requested.displayName }}"
        }

        val closureFile = layout.projectDirectory.file("scripts/approved-dependency-closure.json").asFile
        require(closureFile.isFile) { "approved dependency closure is missing: ${closureFile.path}" }
        val closure = JsonSlurper().parse(closureFile) as Map<*, *>
        val approvedCoordinates = (closure["coordinates"] as List<*>).map { it.toString() }.toSet()
        require(components == approvedCoordinates) {
            "selected dependency components differ from approved closure: selected=$components approved=$approvedCoordinates"
        }
        val selectedEdges = resolution.allDependencies
            .filterIsInstance<ResolvedDependencyResult>()
            .map { dependency ->
                val selected = dependency.selected.id as? ModuleComponentIdentifier
                    ?: error("unsupported dependency-edge target: ${dependency.selected.id.displayName}")
                JsonOutput.toJson(
                    listOf(
                        dependency.from.toEdgeFrom(),
                        dependency.requested.displayName,
                        selected.toPublishedCoordinate(),
                    ),
                )
            }
            .toSortedSet()
        val approvedEdges = (closure["edges"] as List<*>).map { it.toString() }.toSortedSet()
        require(selectedEdges == approvedEdges) {
            "selected dependency edges differ from approved closure"
        }

        val localComponents = components.filter { it.startsWith("consumer.fixture:") }
        require(localComponents.isEmpty()) {
            "Unexpected local project artifacts: $localComponents"
        }

        println("BLUETAPE_SNAPSHOT_REQUESTED=$expectedSnapshot")
        println("R2DBC_VECTOR_DIRECT=${directComponents.sorted().joinToString(",")}")
        println("R2DBC_VECTOR_REQUIRED=${required.sorted().joinToString(",")}")
        println("R2DBC_VECTOR_FORBIDDEN=$forbidden")
        println("R2DBC_VECTOR_GRAPH_SIZE=${components.size}")
    }
}
