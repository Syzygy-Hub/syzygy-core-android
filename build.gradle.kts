plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.ktlint)
    alias(libs.plugins.android.library) apply false
    id("maven-publish")
}

// Single canonical version source — bump only this value on each release.
val syzygyVersion = "3.5.7"

group = "com.github.Syzygy-Hub"
version = syzygyVersion

kotlin {
    jvmToolchain(17)
    coreLibrariesVersion = "2.2.10"
    compilerOptions {
        languageVersion.set(org.jetbrains.kotlin.gradle.dsl.KotlinVersion.KOTLIN_2_2)
        apiVersion.set(org.jetbrains.kotlin.gradle.dsl.KotlinVersion.KOTLIN_2_2)
    }
}

sourceSets {
    main {
        kotlin.srcDirs("src/main/kotlin")
    }
}

dependencies {
    // Syzygy Foundation
    api(libs.syzygy.foundation)

    // Coroutines — api(): Flow, StateFlow and CoroutineScope appear in the public API.
    api(libs.kotlinx.coroutines.core)

    // Unit tests — JUnit 5
    testImplementation(libs.kotlin.test.junit5)
    testImplementation(libs.junit.jupiter)
    testRuntimeOnly(libs.junit.platform.launcher)

    // Coroutines test
    testImplementation(libs.kotlinx.coroutines.test)
}

// ---------------------------------------------------------------------------
// Publishing — JitPack
// ---------------------------------------------------------------------------

val mainSourcesJar by tasks.registering(Jar::class) {
    archiveClassifier.set("sources")
    from(sourceSets["main"].allSource)
}

publishing {
    publications {
        create<MavenPublication>("release") {
            pom {
                developers {
                    developer {
                        id.set("aks5686")
                        name.set("Ayush Kumar Sethi")
                        url.set("https://github.com/aks5686")
                    }
                }
            }
            from(components["java"])
            groupId = "com.github.Syzygy-Hub"
            artifactId = "syzygy-core-android"
            version = syzygyVersion
            artifact(mainSourcesJar)
        }
    }
}

tasks.withType<Test> {
    useJUnitPlatform()
    // The version test reads these files, so a change to them must re-run tests.
    inputs.files("syzygy.yml", "build.gradle.kts")
}

// ---------------------------------------------------------------------------
// ktlint — lint main Kotlin sources via ktlint-cli
// ---------------------------------------------------------------------------

val ktlintCli: Configuration by configurations.creating

dependencies {
    ktlintCli(libs.ktlint.cli)
}

val ktlintCheckSources by tasks.registering(JavaExec::class) {
    group = "verification"
    description = "Runs ktlint against src/main/**/*.kt"
    classpath = ktlintCli
    mainClass.set("com.pinterest.ktlint.Main")
    args = listOf("src/main/**/*.kt")
    workingDir = project.projectDir
}

tasks.named("ktlintCheck") {
    dependsOn(ktlintCheckSources)
}

val ktlintFormatSources by tasks.registering(JavaExec::class) {
    group = "formatting"
    description = "Auto-fixes ktlint violations in src/**/*.kt"
    classpath = ktlintCli
    mainClass.set("com.pinterest.ktlint.Main")
    args = listOf("-F", "src/main/**/*.kt")
    workingDir = project.projectDir
}

tasks.named("ktlintFormat") {
    dependsOn(ktlintFormatSources)
}
