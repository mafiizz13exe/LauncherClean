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
        versionCode = 2
        versionName = "2.0"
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
}
