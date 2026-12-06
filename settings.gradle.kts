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

rootProject.name = "unishield"
include(":app")
include(":test-fake-whatsapp")
project(":test-fake-whatsapp").projectDir = file(".test/fake-whatsapp")
include(":test-fake-whatsapp-business")
project(":test-fake-whatsapp-business").projectDir = file(".test/fake-whatsapp-business")
