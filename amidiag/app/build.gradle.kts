plugins {
    id("com.android.application")
    kotlin("android")
}

android {
    namespace = "fr.aleph00.amidiag"
    compileSdk = 36

    defaultConfig {
        applicationId = "fr.aleph00.amidiag"
        minSdk = 31
        targetSdk = 36
        versionCode = 6
        versionName = "0.4.0"
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

kotlin {
    compilerOptions.jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
}

dependencies {
    implementation("com.google.zxing:core:3.5.3")
    implementation("com.github.mwiede:jsch:2.28.9")
    implementation("org.eclipse.paho:org.eclipse.paho.client.mqttv3:1.2.5")
    testImplementation(kotlin("test-junit"))
    testImplementation("org.json:json:20250517")
    implementation(project(":capture"))
    implementation(project(":decoder"))
}

// Opt-in Android 14 views. Keep the lightweight offline JVM suite usable on its own.
if (providers.gradleProperty("dashboardTests").isPresent) {
    android.sourceSets.getByName("test").java.srcDir("src/robolectric/kotlin")
    android.testOptions.unitTests.isIncludeAndroidResources = true
    dependencies { testImplementation("org.robolectric:robolectric:4.16.1") }
    tasks.withType<Test>().configureEach {
        systemProperty("robolectric.dependency.repo.url", "https://repo.maven.apache.org/maven2")
        maxHeapSize = "1500m"
    }
}
