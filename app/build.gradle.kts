import java.time.Duration
import org.gradle.api.tasks.Sync
import org.gradle.api.tasks.testing.Test

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("com.google.devtools.ksp")
    id("androidx.room")
}
android {
    namespace = "com.hadramout.mobile"
    compileSdk = 36
    defaultConfig {
        applicationId = "com.hadramout.mobile"
        minSdk = 23
        targetSdk = 36
        versionCode = 21
        versionName = "0.7.14-dev"
    }
    buildFeatures { compose = true }
    testOptions { unitTests.isIncludeAndroidResources = true }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}
kotlin { jvmToolchain(17) }
room { schemaDirectory("$projectDir/schemas") }
dependencies {
    implementation(platform("androidx.compose:compose-bom:2025.10.01"))
    implementation("androidx.activity:activity-compose:1.10.1")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.lifecycle:lifecycle-viewmodel-ktx:2.9.4")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.9.4")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")
    implementation("androidx.room:room-runtime:2.8.4")
    implementation("com.github.mwiede:jsch:2.28.9")
    ksp("androidx.room:room-compiler:2.8.4")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.16.1")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.10.2")
}

// Robolectric 4.16.1 / API 35: resolve the exact sandbox JAR through Gradle
// before launching test JVMs. Never fetch SDKs from inside test methods.
val robolectricSdk by configurations.creating {
    isCanBeConsumed = false
    isCanBeResolved = true
    isTransitive = false
}
dependencies {
    add(robolectricSdk.name, "org.robolectric:android-all-instrumented:15-robolectric-13954326-i7")
}
val robolectricSdkDir = layout.buildDirectory.dir("robolectric-sdk")
val prepareRobolectricSdk by tasks.registering(Sync::class) {
    from(robolectricSdk)
    into(robolectricSdkDir)
    doLast {
        check(destinationDir.resolve("android-all-instrumented-15-robolectric-13954326-i7.jar").let {
            it.isFile && it.length() > 0L
        }) { "Required Robolectric SDK missing" }
    }
}
tasks.withType<Test>().configureEach {
    dependsOn(prepareRobolectricSdk)
    inputs.dir(robolectricSdkDir)
    systemProperty("robolectric.dependency.dir", robolectricSdkDir.get().asFile.absolutePath)
    systemProperty("robolectric.offline", "true")
    systemProperty("robolectric.usePreinstrumentedJars", "true")
}


// Explicit local field lab only. Ordinary Core/Release never invoke it.
tasks.register<JavaExec>("runRouterOsPortalLab") {
    val debugLabTests = tasks.named<Test>("testDebugUnitTest")
    group = "verification"
    description = "Manual isolated RouterOS portal lab (read-only by default)"
    dependsOn(debugLabTests)
    classpath(debugLabTests.map { it.classpath }, debugLabTests.map { it.testClassesDirs })
    mainClass.set("com.hadramout.mobile.core.router.RouterOsFieldLab")
    workingDir(rootProject.projectDir)
    timeout.set(Duration.ofMinutes(5))
    doFirst {
        check(System.getenv("CI") != "true" && System.getenv("GITHUB_ACTIONS") != "true") { "Local lab only" }
    }
}
