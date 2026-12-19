pluginManagement {
    repositories {
        google {
            content {
                includeGroupByRegex("com\\.android.*")
                includeGroupByRegex("androidx.*")
                includeGroupByRegex("com\\.google.*")
            }
        }
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositories {
        // Resolve the release archives installed by tools/bootstrap.py without credentials.
        listOf("binance-kmp-connector", "kmp-market-indicators").forEach { artifact ->
            exclusiveContent {
                forRepository { maven { url = uri(".market-deps/$artifact") } }
                filter { includeModuleByRegex("io\\.github\\.kaboom420", "$artifact(-.*)?") }
            }
        }
        google {
            content {
                includeGroupByRegex("com\\.android.*")
                includeGroupByRegex("androidx.*")
                includeGroupByRegex("com\\.google\\.testing.*")
            }
        }
        mavenCentral()
    }
}

rootProject.name = "compose-market-chart"

include(":compose-market-chart-binance")
