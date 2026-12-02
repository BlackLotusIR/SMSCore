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
        // BazaarUpdater (in-app updates through Cafe Bazaar) is only published on JitPack.
        // Limited to that one group so nothing else can be resolved from JitPack.
        maven {
            url = uri("https://jitpack.io")
            content { includeGroup("com.github.cafebazaar") }
        }
    }
}
rootProject.name = "SMSCore"
include(":guard", ":backup", ":mms", ":app")
