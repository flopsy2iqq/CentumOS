// Declarations of system classes that are missing in the public SDK. The system brings the real classes,
// so this module is only for the compiler and never ends up in an APK.
plugins {
    id("com.android.library")
}

android {
    namespace = "org.centumos.pluginapi"
    compileSdk = 35
    defaultConfig { minSdk = 34 }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}
