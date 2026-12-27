import groovy.json.JsonSlurper

plugins {
    alias(libs.plugins.android.app)
    alias(libs.plugins.kotlin.compose)
}

/** Firebase settings from google-services.json. Without that file the app builds without cloud sync. */
val firebase: Map<String, String> = run {
    val text = providers.fileContents(layout.projectDirectory.file("google-services.json")).asText.orNull ?: return@run emptyMap()
    val json = JsonSlurper().parseText(text) as Map<*, *>
    val client = (json["client"] as List<*>).first() as Map<*, *>
    // Type 3 is the web client, which exists once Google sign-in is turned on in the Firebase console.
    val web = (client["oauth_client"] as List<*>).map { it as Map<*, *> }.firstOrNull { it["client_type"] == 3 }
    mapOf(
        "firebase_project" to (json["project_info"] as Map<*, *>)["project_id"].toString(),
        "firebase_key" to ((client["api_key"] as List<*>).first() as Map<*, *>)["current_key"].toString(),
        "firebase_web_client" to web?.get("client_id")?.toString().orEmpty(),
    )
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
    buildFeatures { resValues = true }
    defaultConfig {
        listOf("firebase_project", "firebase_key", "firebase_web_client").forEach { resValue("string", it, firebase[it].orEmpty()) }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }
}

dependencies {
    implementation(project(":shared"))
    implementation(libs.activity.compose)
}
