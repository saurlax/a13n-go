plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

val releaseTag = providers.environmentVariable("RELEASE_TAG").orNull
val releaseCode = releaseTag?.let { tag ->
    val pattern = Regex("""v(0|[1-9][0-9]{0,2})\.(0|[1-9][0-9]?)\.(0|[1-9][0-9]?)(?:-(alpha|beta|rc)\.([1-9][0-9]?))?""")
    val (major, minor, patch, stage, number) = pattern.matchEntire(tag)?.destructured
        ?: error("Expected vMAJOR.MINOR.PATCH with optional -alpha.N, -beta.N or -rc.N (minor and patch 0..99, N 1..99)")
    require(major.toInt() <= 209) { "Release major version must be 0..209" }

    // Reserve three digits for prereleases so the final APK upgrades every preview.
    val build = when (stage) {
        "alpha" -> number.toInt()
        "beta" -> 100 + number.toInt()
        "rc" -> 200 + number.toInt()
        else -> 999
    }
    major.toInt() * 10_000_000 + minor.toInt() * 100_000 + patch.toInt() * 1_000 + build
}

android {
    namespace = "com.saurlax.a13ngo"
    compileSdk = 37

    defaultConfig {
        applicationId = "com.saurlax.a13ngo"
        minSdk = 30
        targetSdk = 37
        versionCode = releaseCode ?: 1
        versionName = releaseTag?.removePrefix("v") ?: "dev"
        ndk { abiFilters += "arm64-v8a" }
    }

    buildFeatures.compose = true

    packaging.jniLibs {
        useLegacyPackaging = true
        keepDebugSymbols += "**/*.so"
    }
}

dependencies {
    implementation(project(":a13n-go-hui"))
    implementation(platform("androidx.compose:compose-bom:2025.08.01"))
    implementation("androidx.activity:activity-compose:1.10.1")
    implementation("androidx.compose.material3:material3")
    implementation("com.squareup.okhttp3:okhttp:5.3.2")
    implementation("org.yaml:snakeyaml:2.4")
}

val runtime = rootProject.layout.projectDirectory.dir(".runtime")
val ndkPath = providers.environmentVariable("ANDROID_NDK_HOME").orElse(
    androidComponents.sdkComponents.sdkDirectory.map { it.dir("ndk/28.2.13676358").asFile.absolutePath },
)
val prepareRuntime by tasks.registering(Exec::class) {
    val script = rootProject.file("scripts/prepare-runtime.sh")
    inputs.file(script)
    inputs.property("ndkPath", ndkPath)
    outputs.dirs(runtime.dir("tawcroot-jniLibs"), runtime.dir("base"))
    commandLine(script.absolutePath, ndkPath.get())
}

val prepareHui by tasks.registering(Exec::class) {
    val script = rootProject.file("scripts/prepare-hui.sh")
    inputs.files(script, rootProject.file("scripts/hui-requirements.txt"), rootProject.file("scripts/wheel-index.py"))
    outputs.dir(runtime.dir("wheel-index"))
    commandLine(script.absolutePath)
}

android.sourceSets["main"].apply {
    jniLibs.directories.add("../.runtime/tawcroot-jniLibs")
    assets.directories.add("../.runtime/base")
    assets.directories.add("../.runtime/wheel-index")
}
tasks.named("preBuild") { dependsOn(prepareRuntime, prepareHui) }
