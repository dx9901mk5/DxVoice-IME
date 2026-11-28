plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "com.dx9901mk5.dxvoiceloghelper"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.dx9901mk5.dxvoiceloghelper"
        minSdk = 26
        targetSdk = 36
        versionCode = 1
        versionName = "1.0.0"

        buildConfigField("String", "GITHUB_REPO_URL", "\"https://github.com/dx9901mk5/DxVoice-IME\"")
        buildConfigField("String", "DEVELOPER_EMAIL", "\"dx9901mk5@gmail.com\"")
        buildConfigField("String", "TARGET_IME_PACKAGE", "\"com.dx9901mk5.pixelvoiceime\"")
    }

    signingConfigs {
        create("release") {
            storeFile = rootProject.file(rootProject.extra["MYAPP_RELEASE_STORE_FILE"] as String)
            storePassword = rootProject.extra["MYAPP_RELEASE_STORE_PASSWORD"] as String
            keyAlias = rootProject.extra["MYAPP_RELEASE_KEY_ALIAS"] as String
            keyPassword = rootProject.extra["MYAPP_RELEASE_KEY_PASSWORD"] as String
        }
    }

    buildTypes {
        debug {
            // Fixed developer signature for both debug and release so upgrades never conflict.
            signingConfig = signingConfigs.getByName("release")
        }
        release {
            signingConfig = signingConfigs.getByName("release")
            isMinifyEnabled = false
            isShrinkResources = false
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

    kotlinOptions {
        jvmTarget = "17"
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
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.ui)
    implementation(libs.androidx.ui.graphics)
    implementation(libs.androidx.ui.tooling.preview)
    implementation(libs.androidx.material3)
    implementation(libs.androidx.material.icons.extended)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.okhttp)
    implementation(libs.shizuku.api)
    implementation(libs.shizuku.provider)
}
