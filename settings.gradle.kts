pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
        // The shared library is on the organisation's website, whose address changes when the
        // organisation is renamed. Builds on GitHub look at their own first.
        listOfNotNull(System.getenv("GITHUB_REPOSITORY_OWNER")?.lowercase(), "cuttleapps").distinct().forEach { owner ->
            maven("https://$owner.github.io/shoal-common/") {
                content { includeGroup("io.github.shoalapps.common") }
            }
        }
    }
}

rootProject.name = "Cinema"
include(":app", ":desktop")
