plugins {
    id("com.eevdf.android-library-convention")
    alias(libs.plugins.ksp)
    alias(libs.plugins.hilt)
}
android {
    namespace = "com.eevdf.capabilities.multidevicesync"
    defaultConfig { minSdk = 31 }
}
dependencies {
    implementation(project(":kernel"))
    implementation(project(":capabilities:task-storage"))
    implementation(project(":capabilities:settings-storage"))
    implementation(project(":capabilities:design-system"))
    implementation(project(":capabilities:navigation-routes"))
    implementation(libs.androidx.documentfile)
    // v6.10.3: SyncFieldGuard accesses TaskDatabase, whose supertype RoomDatabase
    // must be on this modules own compile classpath (task-storages Room dep
    // is implementation, not api, so it is not visible transitively).
    implementation(libs.androidx.room.runtime)
    testImplementation(libs.junit)
    // v6.38.0: the merge engine is tested against a real SQLite file on the JVM.
    testImplementation(libs.sqlite.jdbc)
    testImplementation(kotlin("reflect"))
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
}
