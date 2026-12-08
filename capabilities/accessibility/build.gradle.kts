plugins {
    id("com.eevdf.android-library-convention")
    alias(libs.plugins.ksp)
    alias(libs.plugins.hilt)
}
android {
    namespace = "com.eevdf.capabilities.accessibility"
    defaultConfig { minSdk = 31 }
}
dependencies {
    implementation(project(":kernel"))
    // The bubble's position / draggable / calibrating preferences (AutoSwitchPrefs) are stored there.
    implementation(project(":capabilities:settings-storage"))
    // R.dimen.app_size_bubble, the dot drawable, the AppTheme the calibration screen's theme extends.
    implementation(project(":capabilities:design-system"))
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.appcompat)
    implementation(libs.material)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.hilt.android)
    ksp(libs.hilt.compiler)

    // Unit tests (src/test): BubblePositionTest, BubbleVisibilityTest — pure Kotlin, run on the JVM.
    testImplementation(libs.junit)
}
