// Solstice: a Compose Multiplatform health tracker. :shared is the app, :app is the Android host.
plugins {
    alias(libs.plugins.android.app) apply false
    alias(libs.plugins.android.kmp) apply false
    alias(libs.plugins.kotlin.mpp) apply false
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.kotlin.serialization) apply false
    alias(libs.plugins.compose) apply false
    alias(libs.plugins.ksp) apply false
    alias(libs.plugins.room) apply false
}
