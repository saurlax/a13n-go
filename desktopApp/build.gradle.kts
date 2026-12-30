import org.jetbrains.compose.desktop.application.tasks.AbstractJPackageTask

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

dependencies {
    implementation(project(":a13n-go-hui"))
    implementation(project(":a13n-go-ui"))
    implementation(compose.desktop.currentOs)
    implementation(compose.material3)
}

compose.desktop {
    application {
        mainClass = "com.saurlax.a13ngo.desktop.MainKt"
        buildTypes.release.proguard.configurationFiles.from(project.file("proguard-rules.pro"))
        nativeDistributions {
            packageName = "a13n Go"
            packageVersion = "0.1.0"
            macOS {
                // jpackage requires a positive leading component for the macOS build number.
                packageVersion = "1"
                bundleID = "com.saurlax.a13ngo.desktop"
                iconFile = project.file("src/main/icons/a13n-go.icns")
            }
            windows {
                packageName = "a13n Go"
                menuGroup = "a13n Go"
                iconFile = project.file("src/main/resources/a13n-go-icon.png")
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

if (System.getProperty("os.name").startsWith("Mac")) {
    val nativeSource = file("src/macosMain/Launcher.m")
    val installer = file("src/macosMain/package.sh")
    val sdk = providers.exec {
        commandLine("xcrun", "--sdk", "macosx", "--show-sdk-version")
    }.standardOutput.asText.map { it.trim() }

    tasks.withType<AbstractJPackageTask>().configureEach {
        if (name != "createDistributable" && name != "createReleaseDistributable") return@configureEach
        inputs.files(nativeSource, installer)
        inputs.property("macOS SDK", sdk)
        doLast {
            val app = destinationDir.get().dir("${packageName.get()}.app")
            val status = ProcessBuilder("/bin/sh", installer.path, app.asFile.path, javaHome.get(), nativeSource.path)
                .inheritIO().start().waitFor()
            check(status == 0) { "macOS launcher build failed (exit $status)" }
        }
    }
}
