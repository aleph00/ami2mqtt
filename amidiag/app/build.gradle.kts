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
        versionCode = 5
        versionName = "0.3.0-dev"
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
    implementation("com.github.mwiede:jsch:2.28.9")
    implementation("org.eclipse.paho:org.eclipse.paho.client.mqttv3:1.2.5")
    testImplementation(kotlin("test-junit"))
    testImplementation("org.json:json:20250517")
    implementation(project(":capture"))
    implementation(project(":decoder"))
}
