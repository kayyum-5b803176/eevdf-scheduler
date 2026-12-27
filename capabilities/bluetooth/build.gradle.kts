plugins {
    id("com.eevdf.android-library-convention")
}
android {
    namespace = "com.eevdf.capabilities.bluetooth"
    defaultConfig { minSdk = 31 }
}
dependencies {
    implementation(project(":kernel"))
    // No other capability: whoever wants the bytes of a connection gets them through an interface of its own, which the
    // composition layer answers with BluetoothConnections.open.
    implementation(libs.kotlinx.coroutines.android)
}
