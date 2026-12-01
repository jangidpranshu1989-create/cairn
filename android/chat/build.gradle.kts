import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

// UI screenshot tests (JVM, no emulator): ./gradlew -Pshots :chat:recordPaparazziDebug
if (project.hasProperty("shots")) apply(plugin = "app.cash.paparazzi")

// Cairn Chat: the standalone AI chat app. Same release keystore as the browser, so the two apps can verify each other.
val ksProps = Properties().apply {
    val f = rootProject.file("keystore.properties"); if (f.exists()) f.inputStream().use { load(it) }
}

// The artifact runner is shared with the web app: copy server/web/chat/sandbox.html into the APK's assets.
val sandboxAssets = layout.buildDirectory.dir("generated/sandboxAssets")
val copySandbox = tasks.register<Copy>("copySandboxRunner") {
    from(rootProject.file("../server/web/chat/sandbox.html"))
    into(sandboxAssets)
}
tasks.named("preBuild") { dependsOn(copySandbox) }

android {
    namespace = "app.cairn.chat"
    sourceSets.getByName("main").assets.srcDir(sandboxAssets)
    sourceSets.getByName("test").java.setSrcDirs(if (project.hasProperty("shots")) listOf("src/test/java") else emptyList<String>())
    compileSdk = 35
    buildToolsVersion = "35.0.0"

    defaultConfig {
        applicationId = "app.cairn.chat"
        minSdk = 26
        targetSdk = 35
        versionCode = 12
        versionName = "1.6.0"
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
    implementation("androidx.webkit:webkit:1.18.0")
    // Real backdrop blur for the glass top bar, composer and sheets (falls back to a tint below Android 12).
    implementation("dev.chrisbanes.haze:haze:1.0.2")
    testImplementation("junit:junit:4.13.2")
}
