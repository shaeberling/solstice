import org.jetbrains.compose.ComposeBuildConfig

plugins {
    alias(libs.plugins.kotlin.mpp)
    alias(libs.plugins.android.kmp)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
    alias(libs.plugins.room)
}

kotlin {
    android {
        namespace = "com.saschah.solstice.shared"
        compileSdk { version = release(37) }
        minSdk = 28
        androidResources { enable = true }
        withHostTest {}
    }
    listOf(iosArm64(), iosSimulatorArm64()).forEach {
        it.binaries.framework { baseName = "Shared"; isStatic = true }
    }

    compilerOptions {
        freeCompilerArgs.add("-Xexpect-actual-classes")
        optIn.addAll("kotlin.time.ExperimentalTime", "kotlin.uuid.ExperimentalUuidApi")
    }

    sourceSets {
        commonMain.dependencies {
            val cmp = ComposeBuildConfig.composeVersion
            implementation("org.jetbrains.compose.runtime:runtime:$cmp")
            implementation("org.jetbrains.compose.foundation:foundation:$cmp")
            implementation("org.jetbrains.compose.ui:ui:$cmp")
            implementation("org.jetbrains.compose.components:components-resources:$cmp")
            implementation(libs.haze)
            implementation(libs.haze.glass)
            implementation(libs.coroutines.core)
            implementation(libs.serialization.json)
            implementation(libs.datetime)
            implementation(libs.okio)
            implementation(libs.room.runtime)
            implementation(libs.sqlite.bundled)
            implementation(libs.ktor.core)
            implementation(libs.ktor.negotiation)
            implementation(libs.ktor.json)
        }
        androidMain.dependencies {
            implementation(libs.coroutines.android)
            implementation(libs.ktor.okhttp)
            implementation(libs.activity.compose)
            implementation(libs.health.connect)
            implementation(libs.work)
            implementation(libs.exif)
            implementation(libs.credentials)
            implementation(libs.credentials.play)
            implementation(libs.googleid)
        }
        iosMain.dependencies { implementation(libs.ktor.darwin) }
        commonTest.dependencies {
            implementation(kotlin("test"))
            implementation(libs.coroutines.test)
            implementation(libs.ktor.mock)
        }
    }
}

room { schemaDirectory("$projectDir/schemas") }

dependencies {
    listOf("kspAndroid", "kspIosArm64", "kspIosSimulatorArm64").forEach { add(it, libs.room.compiler) }
}
