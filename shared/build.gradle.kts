plugins {
    id("com.android.library")
    kotlin("multiplatform")
    id("org.jetbrains.compose")
    id("org.jetbrains.kotlin.plugin.compose")
}

kotlin {
    androidTarget {
        compilerOptions.jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
    iosArm64()
    iosSimulatorArm64()
    sourceSets {
        commonMain.dependencies {
            api(compose.runtime)
            api(compose.foundation)
            api("org.jetbrains.compose.material3:material3:1.10.0-alpha05")
            implementation(compose.components.resources)
            implementation("org.jetbrains.compose.ui:ui-backhandler:1.9.3")
            implementation("org.jetbrains.compose.material:material-icons-extended:1.7.3")
        }
        commonTest.dependencies { implementation(kotlin("test")) }
    }
}
android {
    namespace = "dev.ryoku.hub.shared"
    compileSdk = 36
    defaultConfig.minSdk = 29
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}
compose.resources { packageOfResClass = "dev.ryoku.hub.art" }
