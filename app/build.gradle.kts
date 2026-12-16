plugins {
    id("com.android.application")
}

android {
    namespace = "ru.centhis.songbook"
    compileSdk = 37

    defaultConfig {
        applicationId = "ru.centhis.songbook"
        minSdk = 31
        targetSdk = 37
        versionCode = providers.gradleProperty("songbookVersionCode").get().toInt()
        versionName = providers.gradleProperty("songbookVersionName").get()
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    buildTypes {
        debug {
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-dev"
        }
    }
    buildFeatures {
        viewBinding = true
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
        isCoreLibraryDesugaringEnabled = true
    }
    packaging.resources.excludes += setOf(
        "META-INF/LICENSE", "META-INF/LICENSE.txt", "META-INF/NOTICE", "META-INF/NOTICE.txt"
    )
}

androidComponents {
    onVariants(selector().withBuildType("debug")) { variant ->
        providers.gradleProperty("songbookTestVersion").orNull?.toInt()?.let { code ->
            require(code in 1..2_100_000_000) { "Invalid songbookTestVersion" }
            variant.outputs.forEach { it.versionCode.set(code) }
        }
    }
}

dependencies {
    implementation(project(":music"))
    coreLibraryDesugaring("com.android.tools:desugar_jdk_libs_nio:2.1.5")

    implementation("androidx.activity:activity-ktx:1.13.0")
    implementation("androidx.core:core-ktx:1.19.1")
    implementation("androidx.appcompat:appcompat:1.8.0")
    implementation("androidx.constraintlayout:constraintlayout:2.2.2")
    implementation("androidx.recyclerview:recyclerview:1.4.0")
    implementation("com.google.android.material:material:1.14.0")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.11.1")
    implementation("androidx.lifecycle:lifecycle-viewmodel-ktx:2.11.1")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.11.0")

    implementation("com.dropbox.core:dropbox-android-sdk:8.0.2")
    implementation("com.google.android.gms:play-services-auth:22.0.0")
    implementation("com.squareup.okhttp3:okhttp:5.5.1")
    implementation("org.jsoup:jsoup:1.24.1")

    testImplementation("junit:junit:4.13.2")
    androidTestImplementation("androidx.test.ext:junit:1.3.0")
    androidTestImplementation("androidx.test:runner:1.7.0")
}
