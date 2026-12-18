plugins { id("com.android.application"); id("org.jetbrains.kotlin.android") }

android {
    namespace = "it.paleletribu.opere"
    compileSdk = 36
    defaultConfig {
        applicationId = "it.paleletribu.opere"
        minSdk = 28
        targetSdk = 35
        versionCode = 25
        versionName = "Mk 40"
    }
    signingConfigs {
        create("mia") {
            storeFile = rootProject.file("chiave.jks")
            storePassword = "mywatch"
            keyAlias = "mywatch"
            keyPassword = "mywatch"
        }
    }
    buildTypes { getByName("release") { signingConfig = signingConfigs.getByName("mia") } }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    kotlinOptions { jvmTarget = "17" }
}

dependencies {
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.activity:activity-ktx:1.9.3")
}
