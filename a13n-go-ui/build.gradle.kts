plugins {
    kotlin("multiplatform")
    id("com.android.kotlin.multiplatform.library")
    id("org.jetbrains.compose")
    id("org.jetbrains.kotlin.plugin.compose")
}

group = "com.saurlax.a13ngo"
version = "dev"

repositories {
    google()
    mavenCentral()
    gradlePluginPortal()
}

compose.resources {
    packageOfResClass = "com.saurlax.a13ngo.ui.resources"
}

kotlin {
    android {
        namespace = "com.saurlax.a13ngo.ui"
        compileSdk = 37
        minSdk = 30
        androidResources.enable = true
    }
    jvm("desktop")

    sourceSets {
        commonMain.dependencies {
            implementation(compose.runtime)
            implementation(compose.foundation)
            implementation(compose.material3)
            implementation(compose.ui)
            implementation(compose.components.resources)
        }
        // The workspace editors share JSON, YAML and HUI code on Android and desktop.
        listOf(androidMain.get(), getByName("desktopMain")).forEach { target ->
            target.kotlin.srcDir("src/jvmShared/kotlin")
            target.dependencies {
                implementation(project(":a13n-go-hui"))
                implementation("com.squareup.okhttp3:okhttp:5.3.2")
                implementation("org.yaml:snakeyaml:2.4")
            }
        }
        getByName("desktopMain").dependencies {
            implementation("org.json:json:20250517")
        }
        androidMain.dependencies {
            implementation("androidx.activity:activity-compose:1.10.1")
        }
    }
}

// Include the icon licenses in the desktop distribution.
tasks.named<Copy>("desktopProcessResources") {
    from(rootProject.file("app/src/main/assets/licenses")) {
        include("lobehub-icons.txt", "openai-brand.txt")
        into("licenses")
    }
}
