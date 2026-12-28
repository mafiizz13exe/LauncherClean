plugins {
    id("com.android.application")
}

android {
    namespace = "com.mafiizz.controle"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.mafiizz.controle"
        minSdk = 24
        targetSdk = 33
        versionCode = 3
        versionName = "2.1"
    }

    signingConfigs {
        create("fixa") {
            storeFile = file("../../app/launcher.keystore")
            storePassword = "cleanlauncher"
            keyAlias = "launcher"
            keyPassword = "cleanlauncher"
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("fixa")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    lint {
        abortOnError = false
        checkReleaseBuilds = false
    }
}

dependencies {
    implementation("com.journeyapps:zxing-android-embedded:4.3.0")
    implementation("androidx.core:core:1.10.1")
    implementation("androidx.fragment:fragment:1.6.2")
    implementation(platform("org.jetbrains.kotlin:kotlin-bom:1.8.20"))
}
