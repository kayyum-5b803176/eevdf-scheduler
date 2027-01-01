plugins {
    id("com.eevdf.android-library-convention")
    alias(libs.plugins.ksp)
    alias(libs.plugins.hilt)
}
android {
    namespace = "com.eevdf.capabilities.logicgate"
    defaultConfig { minSdk = 26 }   // as task-storage, which asks it
    sourceSets { getByName("test") { java.srcDir("src/test/kotlin") } }
}
dependencies {
    implementation(project(":kernel"))
    implementation(libs.hilt.android)
    ksp(libs.hilt.compiler)
    testImplementation(libs.junit)
}
