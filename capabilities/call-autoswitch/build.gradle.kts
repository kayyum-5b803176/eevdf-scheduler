plugins {
    id("com.eevdf.android-library-convention")
    alias(libs.plugins.ksp)
    alias(libs.plugins.hilt)
}
android {
    namespace = "com.eevdf.capabilities.callautoswitch"
    defaultConfig { minSdk = 31 }
}
dependencies {
    implementation(project(":kernel"))
    implementation(project(":capabilities:settings-storage"))
    implementation(project(":capabilities:design-system"))
    implementation(project(":capabilities:navigation-routes"))   // AppRoutes.bubbleCalibration (the screen lives in `accessibility`)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.appcompat)
    implementation(libs.androidx.activity.ktx)
    implementation(libs.androidx.fragment.ktx)
    implementation(libs.material)
    implementation(libs.androidx.lifecycle.viewmodel.ktx)
    implementation(libs.androidx.lifecycle.livedata.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.hilt.android)
    ksp(libs.hilt.compiler)

    // Unit tests (src/test): the call-switch rules and flow are pure Kotlin, so they run on the JVM with no device.
    // (The bubble's placement and show/hide tests moved to `accessibility` in 6.83.0.)
    testImplementation(libs.junit)
}
