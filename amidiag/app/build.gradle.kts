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
        versionCode = 4
        versionName = "0.2.2"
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
    implementation("org.eclipse.paho:org.eclipse.paho.client.mqttv3:1.2.5")
    testImplementation(kotlin("test-junit"))
    testImplementation("org.json:json:20250517")
    implementation(project(":capture"))
    implementation(project(":decoder"))
}
