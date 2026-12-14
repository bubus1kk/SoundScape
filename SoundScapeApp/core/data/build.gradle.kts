plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.hilt)
    alias(libs.plugins.ksp)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.detekt)
}
android {
    namespace = "com.soundscape.app.core.data"
    compileSdk = 37
    defaultConfig {
        minSdk = 26
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
    lint { abortOnError = true }
}
detekt {
    buildUponDefaultConfig = true
    config.setFrom(rootProject.file("config/detekt/detekt.yml"))
}

// On Windows, Temurin 25.0.3 fails to replace existing DataStore files via File.renameTo.
// Prefer Android Studio's JBR for local unit tests when installed.
if (System.getProperty("os.name").startsWith("Windows")) {
    val studio = providers.environmentVariable("STUDIO_JDK").orNull
        ?: providers.environmentVariable("ProgramFiles").orNull?.let { "$it/Android/Android Studio/jbr" }
    if (studio != null && file("$studio/bin/java.exe").isFile) {
        tasks.withType<Test>().configureEach {
            executable = file("$studio/bin/java.exe").absolutePath
        }
    }
}

dependencies {
    implementation(libs.room.runtime)
    implementation(libs.datastore.preferences)
    implementation(project(":core:database"))
    implementation(libs.hilt.android)
    ksp(libs.hilt.compiler)
    implementation(libs.kotlinx.coroutines.core)
    implementation(libs.retrofit)
    implementation(libs.okhttp)
    implementation(libs.serialization.json)
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.room.runtime)
    androidTestImplementation(libs.mockwebserver)
    androidTestImplementation(libs.okhttp.tls)
    androidTestImplementation(libs.retrofit.serialization)
    androidTestImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.junit)
    testImplementation(libs.retrofit.serialization)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.mockwebserver)
    implementation(project(":core:domain"))
    implementation(project(":core:network"))
}
