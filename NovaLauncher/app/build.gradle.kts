plugins { id("com.android.application") }

android {
    namespace = "com.nova.launcher"
    compileSdk = 34
    defaultConfig {
        applicationId = "com.nova.launcher"
        minSdk = 21          // Android 5.0 и новее
        targetSdk = 34
        versionCode = 1
        versionName = "1.0"
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_1_8
        targetCompatibility = JavaVersion.VERSION_1_8
    }
}
// Зависимостей нет специально: APK получается маленьким и быстрым на старых телефонах.
