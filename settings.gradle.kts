pluginManagement {
    plugins {
        kotlin("jvm") version "2.3.21"
    }
}
rootProject.name = "transport-nethernet"

plugins {
    id("org.gradle.toolchains.foojay-resolver-convention") version ("1.0.0")
}

enableFeaturePreview("TYPESAFE_PROJECT_ACCESSORS")

include("nethernet-impl", "example")

dependencyResolutionManagement {
    repositories {
        mavenCentral()
        maven("https://repo.opencollab.dev/maven-releases")
        maven("https://repo.opencollab.dev/maven-snapshots")
    }
}
