import io.gitlab.arturbosch.detekt.Detekt
import io.gitlab.arturbosch.detekt.DetektCreateBaselineTask
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.dsl.KotlinVersion
import org.jetbrains.kotlin.gradle.tasks.KotlinCompile

plugins {
    kotlin("jvm")
    id("io.gitlab.arturbosch.detekt")
}

java {
    sourceCompatibility = JavaVersion.VERSION_11
    targetCompatibility = JavaVersion.VERSION_11
}


tasks.withType<KotlinCompile>().configureEach {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_11)
        freeCompilerArgs.add("-Xjdk-release=11")
    }
}

// Published code runs inside the consumer's Gradle, on the Kotlin standard library that Gradle
// embeds: 2.2.0 in Gradle 9.0, the oldest release Aalekh supports. Gradle 9.4 and later also warn
// about any build-script dependency whose Kotlin metadata is newer than their embedded compiler
// reads (its own version plus one). So the main compilation targets that floor instead of the
// compiler's own version: language 2.3 writes metadata every Gradle 9.x reads, API 2.2 rejects
// stdlib calls Gradle 9.0 cannot serve, and the published POMs ask for no newer stdlib than that.
// Raising any of these raises the oldest Gradle Aalekh supports. Tests are never published, so
// they compile unpinned.
private val floorLanguageVersion = KotlinVersion.KOTLIN_2_3
private val floorApiVersion = KotlinVersion.KOTLIN_2_2
private val floorStdlibVersion = "2.2.0"

kotlin {
    coreLibrariesVersion = floorStdlibVersion
}

tasks.named<KotlinCompile>("compileKotlin") {
    compilerOptions {
        languageVersion.set(floorLanguageVersion)
        apiVersion.set(floorApiVersion)
        // The compiler flags API 2.2 as deprecated on every module; the floor is deliberate.
        freeCompilerArgs.add("-Xsuppress-version-warnings")
    }
}

private val Project.libs
    get(): VersionCatalog = extensions.getByType<VersionCatalogsExtension>().named("libs")

dependencies {
    testImplementation(libs.findBundle("testing-unit").get())
    testRuntimeOnly(libs.findBundle("testing-unit-runtime").get())
}

tasks.withType<Test>().configureEach {
    useJUnitPlatform()
}

// Static analysis. Each module keeps its own detekt-baseline.xml so newly
// introduced issues fail the build while pre-existing ones stay grandfathered.
// Detekt 1.23.8 embeds the Kotlin 2.0.21 compiler; for newer Kotlin source the
// non-type-resolution rules still work cleanly.
detekt {
    buildUponDefaultConfig = true
    allRules = false
    baseline = file("detekt-baseline.xml")
    autoCorrect = false
    parallel = true
    ignoreFailures = false
}

tasks.withType<Detekt>().configureEach {
    reports {
        html.required.set(true)
        xml.required.set(true)
        sarif.required.set(true)
        md.required.set(false)
        txt.required.set(false)
    }
    // Detekt's Kotlin compiler embeddable lags the project Kotlin version; the
    // mismatch is harmless for non-type-resolution rules but produces a noisy
    // warning otherwise.
    jvmTarget = "11"
}

tasks.withType<DetektCreateBaselineTask>().configureEach {
    jvmTarget = "11"
}
