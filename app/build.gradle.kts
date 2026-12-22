plugins {
    id("com.android.application") version "9.2.1"
    id("org.jetbrains.kotlin.plugin.compose") version "2.2.10"
}

android {
    namespace = "com.saurlax.a13ngo"
    compileSdk = 37

    defaultConfig {
        applicationId = "com.saurlax.a13ngo"
        minSdk = 30
        targetSdk = 37
        versionCode = 1
        versionName = "0.1.0"
        ndk { abiFilters += "arm64-v8a" }
    }

    buildFeatures.compose = true

    packaging.jniLibs {
        useLegacyPackaging = true
        keepDebugSymbols += "**/*.so"
    }
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2025.08.01"))
    implementation("androidx.activity:activity-compose:1.10.1")
    implementation("androidx.compose.material3:material3")
    implementation("com.squareup.okhttp3:okhttp:5.3.2")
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
