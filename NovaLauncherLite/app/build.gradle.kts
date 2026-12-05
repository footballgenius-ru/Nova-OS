plugins { id("com.android.application") }

android {
    namespace = "com.nova.lite"
    compileSdk = 34
    defaultConfig {
        applicationId = "com.nova.lite"
        minSdk = 19          // Android 4.4 и новее
        targetSdk = 34
        versionCode = 1
        versionName = "1.0"
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_1_8
        targetCompatibility = JavaVersion.VERSION_1_8
    }
}
