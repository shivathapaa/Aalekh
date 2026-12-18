plugins {
    id("aalekh.gradle-plugin")
    id("aalekh.publishing")
    id("aalekh.dokka")
    alias(libs.plugins.kotlin.serialization)
}

val pluginVersion = rootProject.extra["pluginVersion"] as String
val pluginArtId = rootProject.extra["pluginArtId"] as String

group = pluginArtId
version = pluginVersion

dependencies {
    implementation(project(":aalekh-model"))
    implementation(project(":aalekh-analysis"))
    implementation(project(":aalekh-report"))
    implementation(libs.kotlinx.serialization.json)

    testImplementation(libs.bundles.testing.unit)
    testRuntimeOnly(libs.bundles.testing.unit.runtime)
}