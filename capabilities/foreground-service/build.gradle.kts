plugins {
    id("com.eevdf.android-library-convention")
}
android {
    namespace = "com.eevdf.capabilities.foregroundservice"
    defaultConfig { minSdk = 26 }
    sourceSets {
        getByName("test") { java.srcDir("src/test/kotlin") }
    }
}
dependencies {
    implementation(project(":kernel"))
    // No other capability: the finished Notification comes through ForegroundNotificationFactory,
    // which the composition layer implements.
    implementation(libs.androidx.core.ktx)
    implementation(libs.kotlinx.coroutines.android)

    testImplementation(libs.junit)
}
