plugins {
    id("com.eevdf.android-library-convention")
    alias(libs.plugins.ksp)
    alias(libs.plugins.hilt)
}
android {
    namespace = "com.eevdf.capabilities.bootreceiver"
    defaultConfig { minSdk = 31 }
}
dependencies {
    implementation(project(":kernel"))
    // The one switch it reads: Settings → platform → alarm → "Restore alarms after reboot" (WakePrefs).
    implementation(project(":capabilities:settings-storage"))
    implementation(libs.androidx.core.ktx)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.hilt.android)
    ksp(libs.hilt.compiler)
}
