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
    }
}

rootProject.name = "CoursePilot"

include(":app")
include(":baselineprofile")
include(":core:design")
include(":core:model")
include(":core:database")
include(":core:network")
include(":core:security")
include(":core:notification")
include(":core:testing")
include(":data:chaoxing")
include(":service:runner")
include(":feature:home")
include(":feature:course")
include(":feature:attendance")
include(":feature:task")
include(":feature:message")
include(":feature:settings")
include(":feature:diagnostic")
