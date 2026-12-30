pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositories {
        google()
        mavenCentral()
    }
}

rootProject.name = "a13n-go"
include(":app", ":a13n-go-hui", ":a13n-go-ui", ":desktopApp")
