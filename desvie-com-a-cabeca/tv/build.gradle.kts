plugins { id("com.android.application") }
android {
    namespace = "com.mafiizz.desvie.tv"
    compileSdk = 34
    defaultConfig { applicationId = "com.mafiizz.desvie.tv"; minSdk = 23; targetSdk = 34; versionCode = 1; versionName = "0.1" }
    sourceSets["main"].java.srcDir("../comum")
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
}
dependencies { implementation("com.google.zxing:core:3.5.3") }
