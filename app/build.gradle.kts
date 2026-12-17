import java.net.URI
import java.security.MessageDigest

plugins {
    alias(libs.plugins.androidApplication)
}

android {
    namespace = "com.alcyon.glyphanki"
    compileSdk = 37
    defaultConfig {
        applicationId = "com.alcyon.glyphanki"
        minSdk = 35
        targetSdk = 37
        versionCode = 15
        versionName = "1.10.1"
    }
    buildTypes {
        debug {
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
        // Installable for local validation. Only sign release with the owner's production key.
        create("candidate") {
            initWith(getByName("release"))
            signingConfig = signingConfigs.getByName("debug")
            matchingFallbacks += "release"
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures.viewBinding = true
    buildFeatures.buildConfig = true
    testOptions.unitTests.isIncludeAndroidResources = true
}

// Nothing publishes the Matrix SDK as an AAR outside Maven. Pin and verify it locally.
val glyphSdk = layout.buildDirectory.file("sdk/glyph-matrix-sdk-2.0.aar")
val fetchGlyphSdk by tasks.registering {
    val revision = "999b1143a6bff0dd79db11d21b92c15c56a346b1"
    val hash = "be00ee9cd7115f6b11984c6e31fe98e298fb726940d1555063610685ef3bbf29"
    val output = glyphSdk.get().asFile
    inputs.property("sha256", hash)
    outputs.file(output)
    doLast {
        val url = "https://raw.githubusercontent.com/Nothing-Developer-Programme/GlyphMatrix-Developer-Kit/$revision/${output.name}"
        val bytes = URI(url).toURL().openConnection().apply {
            connectTimeout = 15000
            readTimeout = 30000
        }.getInputStream().use { it.readBytes() }
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
        check(digest == hash) { "Unexpected Glyph Matrix SDK checksum" }
        output.writeBytes(bytes)
    }
}

dependencies {
    implementation(files(fetchGlyphSdk))
    implementation(libs.androidx.core.ktx)
    implementation(libs.material)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.activity.ktx)
    implementation(libs.androidx.documentfile)
    implementation(libs.jsoup)
    // jsoup references its optional RE2/J adapter in optimized builds.
    implementation(libs.re2j)
    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
    testImplementation(libs.coroutines.test)
}
