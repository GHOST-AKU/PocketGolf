pluginManagement { repositories { google(); mavenCentral(); gradlePluginPortal() } }
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
        if (providers.gradleProperty("stepPartner").orNull=="huawei") {
            maven("https://developer.huawei.com/repo/") {
                content { includeGroupByRegex("com[.]huawei([.].*)?") }
            }
        }
    }
}
rootProject.name = "PocketGolf"
include(":core", ":app")
