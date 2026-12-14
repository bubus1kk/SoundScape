pluginManagement {
    resolutionStrategy {
        eachPlugin {
            if (requested.id.id == "com.google.dagger.hilt.android") {
                useModule("com.google.dagger:hilt-android-gradle-plugin:${requested.version}")
            }
        }
    }
    repositories {
        google {
            content {
                includeGroupByRegex("com\\.android.*")
                includeGroupByRegex("com\\.google.*")
                includeGroupByRegex("androidx.*")
                excludeGroup("com.google.dagger")
            }
        }
        mavenCentral()
        gradlePluginPortal()
    }
}
// GitHub Actions installs JDK 25 before starting Gradle.
buildscript {
    if (!providers.environmentVariable("GITHUB_ACTIONS").map(String::toBoolean).getOrElse(false)) {
        repositories { gradlePluginPortal() }
        dependencies { classpath("org.gradle.toolchains:foojay-resolver:1.0.0") }
    }
}
if (!providers.environmentVariable("GITHUB_ACTIONS").map(String::toBoolean).getOrElse(false)) {
    apply(plugin = "org.gradle.toolchains.foojay-resolver-convention")
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
    }
}

rootProject.name = "SoundScapeApp"
include(":core:domain")
if (providers.gradleProperty("domainOnly").map(String::toBoolean).getOrElse(false)) {
    // Select before Gradle resolves the Android root plugins block.
    rootProject.buildFileName = "domain-only.gradle.kts"
} else {
    include(":core:database", ":core:network", ":app", ":core:data", ":presentation", ":core:designsystem")
}
