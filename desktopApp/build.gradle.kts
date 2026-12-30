plugins {
    kotlin("jvm")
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

sourceSets {
    main {
        kotlin.srcDir("src/jvmMain/kotlin")
    }
}

val javafxVersion = "21.0.6"
val javafxPlatform = when {
    System.getProperty("os.name").startsWith("Mac", ignoreCase = true) ->
        if (System.getProperty("os.arch") == "aarch64") "mac-aarch64" else "mac"
    System.getProperty("os.name").startsWith("Windows", ignoreCase = true) -> "win"
    else -> "linux"
}

dependencies {
    implementation(project(":a13n-go-hui"))
    implementation(compose.desktop.currentOs)
    implementation(compose.material3)
    implementation("org.openjfx:javafx-base:$javafxVersion:$javafxPlatform")
    implementation("org.openjfx:javafx-graphics:$javafxVersion:$javafxPlatform")
    implementation("org.openjfx:javafx-controls:$javafxVersion:$javafxPlatform")
    implementation("org.openjfx:javafx-web:$javafxVersion:$javafxPlatform")
    implementation("org.openjfx:javafx-media:$javafxVersion:$javafxPlatform")
    implementation("org.openjfx:javafx-swing:$javafxVersion:$javafxPlatform")
}

compose.desktop {
    application {
        mainClass = "com.saurlax.a13ngo.desktop.MainKt"
        nativeDistributions {
            packageName = "a13n Go"
            packageVersion = "0.1.0"
            macOS {
                bundleID = "com.saurlax.a13ngo.desktop"
            }
            windows {
                packageName = "a13n Go"
                menuGroup = "a13n Go"
            }
        }
    }
}

val prepareDesktopRuntime by tasks.registering(Exec::class) {
    val script = rootProject.file("scripts/prepare-desktop-runtime.sh")
    inputs.file(script)
    outputs.file(rootProject.file(".runtime/desktop-venv/bin/python"))
    commandLine(script.absolutePath)
}

tasks.withType<JavaExec>().configureEach {
    if (name != "run") return@configureEach
    if (!providers.environmentVariable("A13N_HUI_COMMAND").orNull.isNullOrBlank() ||
        !providers.environmentVariable("A13N_HUI_PYTHON").orNull.isNullOrBlank()
    ) return@configureEach
    dependsOn(prepareDesktopRuntime)
    environment("A13N_HUI_PYTHON", rootProject.file(".runtime/desktop-venv/bin/python").absolutePath)
}
