pluginManagement {
    repositories {
        google {
            content {
                includeGroupByRegex("com\\.android.*")
                includeGroupByRegex("com\\.google.*")
                includeGroupByRegex("androidx.*")
            }
        }
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
    }
}

rootProject.name = "waypoint"

include(":app")
include(":core:model")
include(":core:designsystem")
include(":core:themes")
include(":core:map")
include(":core:location")
include(":core:search")
include(":core:nav")
include(":core:data")
include(":core:update")
include(":core:voice")
include(":core:packs")
include(":core:routing")
include(":feature:game")
include(":car")
include(":baselineprofile")
