plugins {
    id("com.eevdf.android-library-convention")
    alias(libs.plugins.ksp)
    alias(libs.plugins.hilt)
}
android {
    namespace = "com.eevdf.capabilities.tasklistscreen"
    defaultConfig {
        minSdk = 31
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }
    sourceSets {
        getByName("androidTest") { java.srcDir("src/androidTest/kotlin") }
        getByName("test") { java.srcDir("src/test/kotlin") }
    }
}
dependencies {
    implementation(project(":kernel"))
    implementation(project(":capabilities:task-storage"))
    implementation(project(":capabilities:design-system"))
    implementation(project(":capabilities:settings-storage"))
    implementation(project(":capabilities:navigation-routes"))
    implementation(project(":capabilities:task-scheduling"))
    implementation(project(":capabilities:run-history"))
    // The ONE view class it places in activity_main.xml (TimerCardView), plus the controller it hands it
    // and CardClock for the paused-time text. Everything else about the card crosses the event bus.
    implementation(project(":capabilities:timer-card"))
    implementation(project(":capabilities:countdown-timer"))
    implementation(project(":capabilities:notification"))
    // v6.38.0: the multi-device-sync dependency that used to be declared here
    // (flagged debt since v6.10.8) is gone. The sync icon, its status dot and
    // the "data changed elsewhere" reaction are all bus topics now.
    // v6.10.8 (flagged, narrow): reads AlarmActivity.EXTRA_RESTART_AFTER_EXPIRE
    // / EXTRA_TASK_NAME -- Intent-extra-key string constants only, for the
    // hardware-key restart-after-expire path. No reverse dependency exists.
    implementation(project(":capabilities:alarm-ringer"))
    implementation(libs.androidx.recyclerview)
    implementation(libs.androidx.cardview)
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

    // JVM unit tests (src/test): the pure parts, e.g. the screen snapshot's history.
    testImplementation(libs.junit)

    // Instrumented tests (src/androidTest) — InterruptReturnMemoryTest builds the real
    // TaskViewModel on an in-memory Room database, so Room's runtime must be on the test
    // classpath (task-storage declares it `implementation`, which is not transitive).
    androidTestImplementation(libs.junit)
    androidTestImplementation(libs.androidx.test.core)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.androidx.room.runtime)
    androidTestImplementation(libs.androidx.room.ktx)
}
