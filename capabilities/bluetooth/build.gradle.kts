plugins {
    id("com.eevdf.android-library-convention")
    alias(libs.plugins.ksp)
    alias(libs.plugins.hilt)
}
android {
    namespace = "com.eevdf.capabilities.bluetooth"
    defaultConfig { minSdk = 31 }
}
dependencies {
    implementation(project(":kernel"))
    // No other capability: whoever wants the bytes of a connection gets them through the kernel's ConnectionSource.
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.hilt.android)
    ksp(libs.hilt.compiler)
}
