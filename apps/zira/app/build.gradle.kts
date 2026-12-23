plugins { alias(libs.plugins.android.application) }

android {
    namespace = "app.zira"
    compileSdk = 36

    defaultConfig {
        applicationId = "app.zira"
        minSdk = 26
        targetSdk = 36
        versionCode = 1
        versionName = "1.0.0"
    }

    // Sideloaded build, signed with the local debug key, like the other apps here.
    signingConfigs { getByName("debug") }
    buildTypes {
        release {
            isMinifyEnabled = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.getByName("debug")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies { implementation(project(":core")) }
