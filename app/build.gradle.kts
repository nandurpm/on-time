import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("com.google.devtools.ksp")
}

val cloud = Properties().apply {
    file("cloud.properties").takeIf { it.exists() }?.inputStream()?.use { load(it) }
}

// Android Firebase client settings, supplied outside the repository. Not server credentials.
val firebaseResources = mapOf(
    "FIREBASE_PROJECT_ID" to "project_id",
    "FIREBASE_APP_ID" to "google_app_id",
    "FIREBASE_SENDER_ID" to "gcm_defaultSenderId",
    "FIREBASE_API_KEY" to "google_api_key",
)
val firebaseConfig = firebaseResources.mapValues { (key, _) ->
    providers.environmentVariable(key).orNull?.trim().orEmpty()
}
val firebaseConfigured = firebaseConfig.values.any(String::isNotEmpty)
if (firebaseConfigured) {
    require(firebaseConfig.values.all { it.matches(Regex("[A-Za-z0-9:_-]+")) }) {
        "Set all four Firebase Android configuration values, or leave all four unset."
    }
}
// Single-device builds must never join the live audience.
val firebaseBroadcastEnabled = providers.environmentVariable("FIREBASE_BROADCAST_ENABLED").orNull == "true"
require(!firebaseBroadcastEnabled || firebaseConfigured) {
    "Broadcast enrollment requires a complete Firebase Android configuration."
}
val firebaseTestDeviceScreen = providers.environmentVariable("FIREBASE_TEST_DEVICE_SCREEN").orNull == "true"
require(!firebaseTestDeviceScreen || (firebaseConfigured && !firebaseBroadcastEnabled)) {
    "The test-device screen requires Firebase and must not join the live audience."
}
val localVersionName = providers.fileContents(rootProject.layout.projectDirectory.file(".github/release-version"))
    .asText.get().trim().removePrefix("v")
val localVersionParts = localVersionName.split('.').map(String::toInt)
val localVersionCode = 100_000 + localVersionParts[0] * 1_000_000 +
    localVersionParts[1] * 1_000 + localVersionParts[2]

android {
    namespace = "dev.ontime"
    compileSdk = 35
    defaultConfig {
        applicationId = "dev.ontime"
        minSdk = 26
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        targetSdk = 35
        // CI injects the exact release values; local builds use the repository release marker.
        versionCode = providers.environmentVariable("VERSION_CODE").orNull?.toInt() ?: localVersionCode
        versionName = providers.environmentVariable("VERSION_NAME").orNull ?: localVersionName
        buildConfigField("boolean", "FIREBASE_BROADCAST_ENABLED", firebaseBroadcastEnabled.toString())
        buildConfigField("boolean", "FIREBASE_TEST_DEVICE_SCREEN", firebaseTestDeviceScreen.toString())
        if (firebaseConfigured) firebaseResources.forEach { (key, resource) ->
            resValue("string", resource, firebaseConfig.getValue(key))
        }
        for (key in listOf("SUPABASE_URL", "SUPABASE_ANON_KEY")) {
            val value = providers.environmentVariable(key).orNull?.takeIf { it.isNotBlank() } ?: providers.gradleProperty(key).orNull ?: cloud.getProperty(key, "")
            require(value.none { it == '"' || it == '\\' || it.isWhitespace() })
            buildConfigField("String", key, "\"" + value + "\"")
        }
    }
    signingConfigs {
        if (System.getenv("SIGNING_STORE") != null) create("production") {
            storeFile = file(System.getenv("SIGNING_STORE"))
            storePassword = System.getenv("SIGNING_STORE_PASSWORD")
            keyAlias = System.getenv("SIGNING_ALIAS")
            keyPassword = System.getenv("SIGNING_KEY_PASSWORD")
        }
    }
    buildTypes {
        debug {
            // A Firebase smoke build needs the Firebase client's registered package.
            if (!firebaseConfigured && providers.environmentVariable("ONTIME_UPGRADE_FIXTURE").orNull != "true") {
                applicationIdSuffix = ".debug"
            }
            buildConfigField("String", "SUPABASE_URL", "\"\"")
            buildConfigField("String", "SUPABASE_ANON_KEY", "\"\"")
        }
        release {
            signingConfig = signingConfigs.findByName("production")
            isMinifyEnabled = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }
    buildFeatures { compose = true; buildConfig = true }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
}
ksp { arg("room.schemaLocation", "${projectDir}/schemas") }
kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }

dependencies {
    implementation(platform("androidx.compose:compose-bom:2025.04.01"))
    implementation("androidx.activity:activity-compose:1.10.1")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-core")
    implementation("androidx.compose.animation:animation")
    implementation("androidx.fragment:fragment-ktx:1.8.8")
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.work:work-runtime-ktx:2.10.1")
    implementation("com.google.firebase:firebase-messaging:25.0.1")
    implementation("androidx.room:room-runtime:2.7.1")
    implementation("androidx.room:room-ktx:2.7.1")
    ksp("androidx.room:room-compiler:2.7.1")
    implementation("com.google.code.gson:gson:2.11.0")
    testImplementation("junit:junit:4.13.2")
    androidTestImplementation(platform("androidx.compose:compose-bom:2025.04.01"))
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
    androidTestImplementation("androidx.test:runner:1.6.2")
    androidTestImplementation("androidx.test:core-ktx:1.6.1")
    androidTestImplementation("androidx.room:room-testing:2.7.1")
    androidTestImplementation("androidx.compose.ui:ui-test-junit4")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
}
