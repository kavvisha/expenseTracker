import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import java.util.Properties

// Bug reports go through the bug relay (Cloudflare Worker in bug-relay/), which holds the GitHub token.
// Put `bugRelayUrl=https://….workers.dev` and `bugRelayKey=…` (the Worker's APP_KEY) in
// local.properties, which is git-ignored, or pass them with -P. Optional: `githubIssuesRepo=owner/name`
// for the browser fallback. Without a relay the app opens a prefilled GitHub page in the browser.
val localProperties = Properties().apply {
    rootProject.file("local.properties").takeIf { it.exists() }?.inputStream()?.use { load(it) }
}

fun buildSetting(name: String): String =
    ((project.findProperty(name) as String?) ?: localProperties.getProperty(name) ?: "").trim()

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "com.kavvisha.smsexpensetracker"
    compileSdk = 36

    defaultConfig {
        // Same id as the Expo app, so this build replaces it on the phone.
        applicationId = "com.kavvisha.smsexpensetracker"
        // Android 11: SQLite 3.28+ (UPSERT) and named regex groups.
        minSdk = 30
        targetSdk = 36
        versionCode = 1
        versionName = "1.0.0"

        buildConfigField("String", "BUG_RELAY_URL", "\"${buildSetting("bugRelayUrl")}\"")
        buildConfigField("String", "BUG_RELAY_KEY", "\"${buildSetting("bugRelayKey")}\"")
        buildConfigField("String", "GITHUB_ISSUES_REPO", "\"${buildSetting("githubIssuesRepo")}\"")
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            // Personal-use app: sign release builds with the local debug key so they sideload directly.
            signingConfig = signingConfigs.getByName("debug")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

dependencies {
    implementation(project(":core"))

    val composeBom = platform("androidx.compose:compose-bom:2025.10.01")
    implementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-core")
    implementation("androidx.compose.ui:ui-tooling-preview")
    debugImplementation("androidx.compose.ui:ui-tooling")

    implementation("androidx.core:core-ktx:1.17.0")
    implementation("androidx.activity:activity-compose:1.11.0")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.9.4")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.9.4")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")
}
