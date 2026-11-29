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
    // Build-only: NotificationContentBuilder.build() hands startForeground() its Notification.
    implementation(project(":capabilities:notification"))
    implementation(libs.androidx.core.ktx)
    implementation(libs.kotlinx.coroutines.android)

    testImplementation(libs.junit)
}
