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
        // No repositories are added for sherpa-onnx: the AAR is a GitHub release
        // asset (not published to Maven Central) and is vendored in app/libs.
    }
}

rootProject.name = "MeetingNotes"
include(":app")
