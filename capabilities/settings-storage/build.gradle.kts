plugins {
    id("com.eevdf.android-library-convention")
    alias(libs.plugins.ksp)
}
android {
    namespace = "com.eevdf.capabilities.settingsstorage"
    defaultConfig { minSdk = 26 }
}
dependencies {
    implementation(project(":kernel"))
    implementation(libs.androidx.core.ktx)
    // DisplayPrefs applies AppCompatDelegate night mode directly.
    implementation(libs.androidx.appcompat)
    // AppPreferences is a @Qualifier annotation (javax.inject).
    implementation(libs.hilt.android)
    // Setting and SettingDao: this capability owns the table, task-storage only holds the database it is in (7.81.0).
    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)
    implementation(libs.kotlinx.coroutines.android)
    testImplementation(libs.junit)
}
