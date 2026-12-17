import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

// UI screenshot tests (JVM, no emulator): ./gradlew -Pshots :kairo:recordPaparazziDebug
if (project.hasProperty("shots")) apply(plugin = "app.cash.paparazzi")

// Kairo: proactive personal agent app. Signed with the same release key as the Cairn browser so the browser's
// bridge (signature-checked) lets Kairo search and browse live on this phone.
val ksProps = Properties().apply {
    val f = rootProject.file("keystore.properties"); if (f.exists()) f.inputStream().use { load(it) }
}

// Block math is drawn by KaTeX, bundled from the web app (no network needed).
val katexAssets = layout.buildDirectory.dir("generated/katexAssets")
val copyKatex = tasks.register<Copy>("copyKatex") {
    from(rootProject.file("../server/web/chat/vendor/katex")) { include("katex.min.js", "katex.min.css", "fonts/*.woff2", "LICENSE") }
    into(katexAssets.map { it.dir("katex") })
}
tasks.named("preBuild") { dependsOn(copyKatex) }

android {
    namespace = "app.kairo"
    sourceSets.getByName("main").assets.srcDir(katexAssets)
    // Screenshot tests only compile with -Pshots (they need the Paparazzi plugin); plain unit tests always run.
    if (project.hasProperty("shots")) sourceSets.getByName("test").java.srcDir("src/testShots/java")
    compileSdk = 35
    buildToolsVersion = "35.0.0"

    defaultConfig {
        applicationId = "app.kairo"
        minSdk = 26
        targetSdk = 35
        versionCode = 1
        versionName = "1.0.0"
        buildConfigField("String", "DEFAULT_SERVER", "\"${(project.findProperty("cairnServer") as String?) ?: "https://cairn-cloud-zzhe.onrender.com"}\"")
    }

    signingConfigs {
        if (ksProps.isNotEmpty()) create("release") {
            storeFile = rootProject.file(ksProps["storeFile"] as String)
            storePassword = ksProps["storePassword"] as String
            keyAlias = ksProps["keyAlias"] as String
            keyPassword = ksProps["keyPassword"] as String
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.findByName("release")
                ?: if (System.getenv("CAIRN_ALLOW_DEBUG_SIGNING") == "1") signingConfigs.getByName("debug") else null
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    buildFeatures { compose = true; buildConfig = true }
    packaging { resources.excludes += "/META-INF/{AL2.0,LGPL2.1}" }
    testOptions { unitTests.isReturnDefaultValues = true }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2024.12.01")
    implementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
    // New for Kairo: WorkManager runs tasks after the app closes, survives reboots, and gives event triggers
    // (content-URI triggers on the calendar) and the Daily Brief schedule with retries.
    implementation("androidx.work:work-runtime-ktx:2.10.0")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
}
