plugins {
    id("com.android.application") version "9.2.1"
}

android {
    namespace = "io.github.saurlax.a13ngo"
    compileSdk = 37

    defaultConfig {
        applicationId = "io.github.saurlax.a13ngo"
        minSdk = 30
        targetSdk = 37
        versionCode = 1
        versionName = "0.1.0"
        ndk { abiFilters += "arm64-v8a" }
    }

    packaging.jniLibs {
        useLegacyPackaging = true
        keepDebugSymbols += "**/*.so"
    }
}

val runtime = rootProject.layout.projectDirectory.dir(".runtime")
val prepareRuntime by tasks.registering(Exec::class) {
    val script = rootProject.file("scripts/prepare-runtime.sh")
    inputs.file(script)
    outputs.dirs(runtime.dir("jniLibs"), runtime.dir("assets"))
    commandLine(script.absolutePath)
}

android.sourceSets["main"].apply {
    jniLibs.directories.add("../.runtime/jniLibs")
    assets.directories.add("../.runtime/assets")
}
tasks.named("preBuild") { dependsOn(prepareRuntime) }
