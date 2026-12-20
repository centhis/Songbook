// Songbook (C) 2022-2026 Sergey Papulov. GPL-3.0-only with additional permission in GOOGLE-PLAY-SERVICES-EXCEPTION.txt.

pluginManagement {
    repositories {
        google {
            content {
                includeGroupByRegex("com[.]android(.*)")
                includeGroupByRegex("androidx[.].*")
                includeGroupByRegex("com[.]google[.]testing(.*)")
            }
        }
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google {
            content {
                includeGroupByRegex("androidx[.].*")
                includeGroupByRegex("com[.]android(.*)")
                includeGroup("com.google.ai.edge.litert")
                includeGroupByRegex("com[.]google[.]android(.*)")
                includeGroupByRegex("com[.]google[.]testing(.*)")
            }
        }
        mavenCentral()
    }
}
rootProject.name = "Songbook"
include(":app", ":music")
