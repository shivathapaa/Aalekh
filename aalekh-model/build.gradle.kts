plugins {
    id("aalekh.kotlin-library")
    id("aalekh.maven-publish")
    id("aalekh.dokka")
    alias(libs.plugins.kotlin.serialization)
}

dependencies {
    api(libs.kotlinx.serialization.json)

    testImplementation(libs.bundles.testing.unit)
    testRuntimeOnly(libs.bundles.testing.unit.runtime)
}

val pluginVersion = rootProject.extra["pluginVersion"] as String
val pluginArtId = rootProject.extra["pluginArtId"] as String

group = pluginArtId
version = pluginVersion

tasks.named<ProcessResources>("processResources") {
    val version = libs.versions.plugin.version.get()
    inputs.property("version", version)

    filesMatching("aalekh.properties") {
        expand("version" to version)
    }
}