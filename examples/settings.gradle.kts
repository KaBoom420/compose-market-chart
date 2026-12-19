pluginManagement {
    repositories { google(); mavenCentral(); gradlePluginPortal() }
}

dependencyResolutionManagement {
    repositories {
        exclusiveContent {
            forRepository { maven { url = uri("../build/staging") } }
            filter { includeModuleByRegex("io\\.github\\.kaboom420", "compose-market-chart(-.*)?") }
        }
        listOf("kmp-market-indicators", "binance-kmp-connector").forEach { artifact ->
            exclusiveContent {
                forRepository { maven { url = uri("../.market-deps/$artifact") } }
                filter { includeModuleByRegex("io\\.github\\.kaboom420", "$artifact(-.*)?") }
            }
        }
        google { content { includeGroupByRegex("androidx.*"); includeGroupByRegex("com\\.google.*") } }
        mavenCentral()
    }
}

rootProject.name = "chart-examples"
