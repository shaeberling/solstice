plugins {
    alias(libs.plugins.android.app)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "com.saschah.solstice"
    compileSdk { version = release(37) }
    defaultConfig {
        applicationId = "com.saschah.solstice"
        minSdk = 28
        targetSdk = 36
        versionName = providers.gradleProperty("solsticeVersionName").get()
        versionCode = providers.gradleProperty("solsticeVersionCode").get().toInt()
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
        }
    }
}

dependencies {
    implementation(project(":shared"))
    implementation(libs.activity.compose)
}
