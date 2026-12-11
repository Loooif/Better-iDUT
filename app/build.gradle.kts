plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "com.dlut.idut"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.dlut.idut"
        minSdk = 24
        targetSdk = 34
        versionCode = 1000
        versionName = "1.0.0"
    }

    signingConfigs {
        create("release") {
            storeFile = rootProject.file("idut-release.jks")
            storePassword = "idut2026release"
            keyAlias = "idut"
            keyPassword = "idut2026release"
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("release")
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlin {
        compilerOptions {
            jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
        }
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
}

dependencies {
    testImplementation("junit:junit:4.13.2")
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.webkit:webkit:1.12.1")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")

    implementation(platform("androidx.compose:compose-bom:2025.09.00"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material:material-icons-extended")
    // Compose 拖拽排序（LazyGrid/Column 通用，HomeAssistant 等在用）
    implementation("sh.calvin.reorderable:reorderable:3.0.0")

    // 真实毛玻璃 + 玻璃折射光效（Liquid Glass 的 Android 实现）
    implementation("dev.chrisbanes.haze:haze:1.7.2")
    // 真液态玻璃：AGSL 镜片折射 + 色散 + 高光（Android 13+）
    implementation("io.github.kyant0:backdrop:1.0.6")

    debugImplementation("androidx.compose.ui:ui-tooling")
}
