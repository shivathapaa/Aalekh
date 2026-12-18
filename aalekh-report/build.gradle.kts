plugins {
    id("aalekh.kotlin-library")
    id("aalekh.maven-publish")
    id("aalekh.dokka")
    alias(libs.plugins.kotlin.serialization)
}

val pluginVersion = rootProject.extra["pluginVersion"] as String
val pluginArtId = rootProject.extra["pluginArtId"] as String

group = pluginArtId
version = pluginVersion

dependencies {
    api(project(":aalekh-model"))
    implementation(project(":aalekh-analysis"))

    testImplementation(libs.bundles.testing.unit)
    testRuntimeOnly(libs.bundles.testing.unit.runtime)
}