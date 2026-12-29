plugins {
    id("com.eevdf.android-library-convention")
    alias(libs.plugins.ksp)
    alias(libs.plugins.hilt)
}
android {
    namespace = "com.eevdf.composition"
    defaultConfig { minSdk = 31 }
}
// The names of all capabilities, as settings.gradle.kts found them.
val capabilities = rootProject.project(":capabilities").childProjects.keys.sorted()

dependencies {
    implementation(project(":kernel"))

    // 7.90.0: every capability there is; settings.gradle.kts finds them.
    capabilities.forEach { implementation(project(":capabilities:$it")) }

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.room.runtime)
    implementation(libs.hilt.android)
    ksp(libs.hilt.compiler)
}
