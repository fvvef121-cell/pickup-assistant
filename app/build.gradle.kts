plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
    id("com.google.devtools.ksp")
}

android {
    namespace = "local.pickup.assistant"
    compileSdk = 37

    defaultConfig {
        applicationId = "local.pickup.assistant"
        minSdk = 26
        targetSdk = 37
        versionCode = 8
        versionName = "1.0.0"
    }

    buildFeatures { compose = true }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

ksp {
    arg("room.schemaLocation", file("schemas").absolutePath)
}

dependencies {
    implementation("androidx.room:room-runtime:2.8.4")
    ksp("androidx.room:room-compiler:2.8.4")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.16.1")
    testImplementation("org.json:json:20240303")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
    implementation("androidx.activity:activity-compose:1.13.0")
    implementation(platform("androidx.compose:compose-bom:2026.03.00"))
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.ui:ui")
}

// Changes to external test fixtures and Android's raw resources must invalidate the JVM tests.
tasks.withType<Test>().configureEach {
    providers.gradleProperty("robolectricDir").orNull?.let { directory ->
        systemProperty("robolectric.offline", "true")
        systemProperty("robolectric.dependency.dir", rootProject.file(directory).absolutePath)
    }
    inputs.file(rootProject.file("fixtures/stage5.txt"))
    inputs.file(rootProject.file("fixtures/stage6.txt"))
    inputs.dir(project.file("schemas"))
    inputs.file(rootProject.file("fixtures/stage3.txt"))
    inputs.file(rootProject.file("fixtures/expected.json"))
    inputs.file(project.file("src/main/res/raw/pickup_rules.json"))
    systemProperty("pickup.root", rootProject.projectDir.absolutePath)
}
