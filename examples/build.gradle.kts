plugins {
    kotlin("jvm") version "2.5.0"
    id("org.jetbrains.kotlin.plugin.compose") version "2.5.0"
    id("org.jetbrains.compose") version "1.13.0"
}

kotlin {
    jvmToolchain(21)
    compilerOptions { allWarningsAsErrors.set(true) }
}

dependencies {
    implementation(compose.desktop.currentOs)
    implementation("io.github.kaboom420:compose-market-chart-binance:0.3.0")
}

compose.desktop {
    application { mainClass = "MainKt" }
}
