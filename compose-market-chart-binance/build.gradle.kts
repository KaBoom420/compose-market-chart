import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.dsl.abi.ExperimentalAbiValidation
import org.jetbrains.kotlin.gradle.tasks.Kotlin2JsCompile
import org.jetbrains.kotlin.gradle.tasks.KotlinNativeCompile

plugins {
    alias(libs.plugins.kmp)
    alias(libs.plugins.compose)
    alias(libs.plugins.compose.compiler)
    alias(libs.plugins.android)
    alias(libs.plugins.dokka)
    alias(libs.plugins.maven)
}

group = "io.github.kaboom420"
version = "0.3.0"

kotlin {
    explicitApi()
    compilerOptions { allWarningsAsErrors.set(true) }
    @OptIn(ExperimentalAbiValidation::class)
    abiValidation()
    jvmToolchain(21)
    jvm { compilerOptions.jvmTarget.set(JvmTarget.JVM_17) }
    android {
        namespace = "io.github.kaboom420.chart.binance"
        compileSdk { version = release(37) { minorApiLevel = 2 } }
        minSdk = 26
        androidResources.enable = true
        withHostTest {}
        withDeviceTestBuilder {
            sourceSetTreeName = "test"
        }.configure {
            instrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        }
        compilerOptions.jvmTarget.set(JvmTarget.JVM_17)
    }
    wasmJs {
        browser {
            testTask { useKarma { useChromeHeadless() } }
        }
        // Compose UI loads the Skiko browser runtime through webpack in the test bundle.
        binaries.executable()
    }
    iosArm64()
    iosSimulatorArm64()

    sourceSets {
        commonMain.dependencies {
            api(project(":"))
            api("io.github.kaboom420:kmp-market-indicators:0.3.0")
            api("io.github.kaboom420:binance-kmp-connector:0.3.0")
            api("org.jetbrains.compose.runtime:runtime:${libs.versions.compose.get()}")
            api("org.jetbrains.compose.ui:ui:${libs.versions.compose.get()}")
            implementation("org.jetbrains.compose.foundation:foundation:${libs.versions.compose.get()}")
        }
        jvmTest.dependencies {
            implementation("org.jetbrains.compose.ui:ui-test-junit4-desktop:${libs.versions.compose.get()}")
        }
        commonTest.dependencies {
            implementation(kotlin("test"))
            implementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.11.0")
        }
        getByName("androidDeviceTest").dependencies { implementation(libs.android.runner) }
        if (providers.environmentVariable("RUN_PUBLIC_FEED").orNull == "true") {
            getByName("wasmJsTest").kotlin.srcDir("src/publicBrowserTest/kotlin")
        }
    }
}

// An explicit network probe must perform fresh I/O even when offline tests are cached.
val publicProbe = providers.environmentVariable("RUN_PUBLIC_FEED").map { it == "true" }.orElse(false)
tasks.matching { it.name == "jvmTest" || it.name == "wasmJsBrowserTest" }.configureEach {
    inputs.property("publicProbe", publicProbe)
    outputs.upToDateWhen { !publicProbe.get() }
    outputs.doNotCacheIf("Opt-in public market checks") { publicProbe.get() }
}

// If both are explicitly requested, verify only after writing the new baseline.
// A normal check never updates a checked-in public API file.
tasks.matching { it.name == "checkKotlinAbi" }.configureEach { mustRunAfter("updateKotlinAbi") }

// Keep local paths out of JS, Wasm and native artifacts and their source maps.
val relativeSources = "-Xklib-relative-path-base=${layout.projectDirectory.asFile.absolutePath}"
tasks.withType<KotlinNativeCompile>().configureEach { compilerOptions.freeCompilerArgs.add(relativeSources) }
tasks.withType<Kotlin2JsCompile>().configureEach { compilerOptions.freeCompilerArgs.add(relativeSources) }

val repositoryUrl = "https://github.com/KaBoom420/compose-market-chart"

dokka {
    moduleName.set("Compose Market Chart for Binance")
    moduleVersion.set(project.version.toString())
    dokkaPublications.configureEach {
        failOnWarning.set(true)
        suppressInheritedMembers.set(true)
        suppressObviousFunctions.set(true)
    }
    dokkaSourceSets.configureEach {
        reportUndocumented.set(true)
        sourceLink {
            localDirectory.set(layout.projectDirectory.dir("src"))
            remoteUrl.set(uri("$repositoryUrl/blob/v${project.version}/compose-market-chart-binance/src"))
            remoteLineSuffix.set("#L")
        }
    }
    dokkaSourceSets.named("commonMain") {
        includes.from("docs/module.md")
    }
}

val projectNotices = listOf("LICENSE", "NOTICE", "TRADEMARKS.md", "THIRD-PARTY-NOTICES.txt")
val documentationNotices = projectNotices.map { rootProject.layout.projectDirectory.file(it).asFile to it }
val documentationFolder = layout.buildDirectory.dir("dokka/html")
tasks.named("dokkaGeneratePublicationHtml") {
    inputs.files(documentationNotices.map { it.first })
    doLast {
        for ((file, path) in documentationNotices) {
            file.copyTo(documentationFolder.get().file(path).asFile, overwrite = true)
        }
    }
}

tasks.withType<Jar>().configureEach {
    if (name == "jvmJar" || name.endsWith("SourcesJar") || name.endsWith("DokkaJavadocJar")) {
        from(projectNotices.map { rootProject.file(it) }) { into("META-INF") }
    }
}

mavenPublishing {
    coordinates(project.group.toString(), project.name, project.version.toString())
    if (providers.gradleProperty("central").orNull == "true") {
        publishToMavenCentral()
        signAllPublications()
    }
    pom {
        name.set("Compose Market Chart for Binance")
        description.set("Drop-in public Binance market data and indicator integration for Compose Market Chart.")
        url.set(repositoryUrl)
        licenses {
            license {
                name.set("Apache License, Version 2.0")
                url.set("https://www.apache.org/licenses/LICENSE-2.0.txt")
                distribution.set("repo")
            }
        }
        developers {
            developer {
                id.set("KaBoom420")
                name.set("KaBoom420")
                url.set("https://github.com/KaBoom420")
            }
        }
        scm {
            url.set(repositoryUrl)
            connection.set("scm:git:$repositoryUrl.git")
            developerConnection.set("scm:git:ssh://git@github.com/KaBoom420/compose-market-chart.git")
        }
    }
}

publishing {
    repositories {
        maven {
            name = "staging"
            url = rootProject.layout.buildDirectory.dir("staging").get().asFile.toURI()
        }
    }
}
