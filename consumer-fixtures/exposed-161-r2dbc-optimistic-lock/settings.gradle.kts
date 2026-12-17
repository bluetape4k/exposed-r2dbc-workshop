pluginManagement {
    repositories {
        mavenCentral()
    }
    plugins {
        id("org.jetbrains.kotlin.jvm") version "2.4.0"
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        maven {
            name = "centralSnapshots"
            url = uri("https://central.sonatype.com/repository/maven-snapshots/")
            mavenContent { snapshotsOnly() }
            content {
                includeGroupByRegex("io\\.github\\.bluetape4k(\\..*)?")
            }
        }
        mavenCentral {
            content {
                excludeGroupByRegex("io\\.github\\.bluetape4k(\\..*)?")
            }
        }
    }
}

rootProject.name = "bluetape4k-exposed-r2dbc-optimistic-lock-consumer"
