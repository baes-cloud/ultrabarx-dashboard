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
        // JitPack only for Sanytron's plugin SDK, nothing else may resolve from it.
        maven("https://jitpack.io") {
            content { includeGroup("com.github.Qinkunex") }
        }
    }
}
// Single-module project: this folder is the app.
rootProject.name = "UltraBar"
