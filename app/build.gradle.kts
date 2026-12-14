import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

val releaseSigningProps = Properties().apply {
    val file = rootProject.file("signing.properties")
    if (file.isFile) file.inputStream().use(::load)
}
fun signingValue(prop: String, env: String): String? =
    System.getenv(env)?.takeIf { it.isNotBlank() } ?: releaseSigningProps.getProperty(prop)?.takeIf { it.isNotBlank() }

android {
    namespace = "jp.bulud.island"
    compileSdk = 36
    defaultConfig {
        applicationId = "jp.bulud.island"
        minSdk = 29
        targetSdk = 36
        versionCode = 83
        versionName = "1.3-Beta-2"
    }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    kotlinOptions { jvmTarget = "17" }
    buildFeatures { compose = true }
    signingConfigs {
        val storePath = signingValue("storeFile", "ISLAND_RELEASE_STORE_FILE")
        val storePass = signingValue("storePassword", "ISLAND_RELEASE_STORE_PASSWORD")
        val alias = signingValue("keyAlias", "ISLAND_RELEASE_KEY_ALIAS")
        val keyPass = signingValue("keyPassword", "ISLAND_RELEASE_KEY_PASSWORD")
        if (storePath != null && storePass != null && alias != null && keyPass != null) {
            create("release") {
                storeFile = rootProject.file(storePath)
                storePassword = storePass
                keyAlias = alias
                keyPassword = keyPass
            }
        }
    }
    buildTypes {
        release {
            isMinifyEnabled = true
            signingConfig = signingConfigs.findByName("release")
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }
    testOptions { unitTests.isReturnDefaultValues = true }
}
dependencies {
    implementation("androidx.activity:activity-compose:1.10.1")
    implementation("androidx.compose.ui:ui:1.8.3")
    implementation("androidx.compose.material3:material3:1.4.0-alpha18")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.9.1")
    implementation("com.github.MuntashirAkon:libadb-android:3.1.1")
    implementation("org.conscrypt:conscrypt-android:2.5.3")
    implementation("org.bouncycastle:bcpkix-jdk15to18:1.81")
    implementation("org.yaml:snakeyaml:2.5")
    testImplementation("junit:junit:4.13.2")
}
