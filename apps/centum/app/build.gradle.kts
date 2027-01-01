plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "org.centumos.centum"
    compileSdk = 35

    defaultConfig {
        applicationId = "org.centumos.centum"
        minSdk = 34
        targetSdk = 35
        versionCode = 1
        versionName = "0.1"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }
    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "keep.pro")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    lint {
        error += listOf("MissingTranslation", "ExtraTranslation")
        abortOnError = true
    }
}

// The app has no outside runtime dependencies on purpose: it must open fast on a 4 GB phone.
dependencies {
    compileOnly("androidx.annotation:annotation:1.9.1")
    compileOnly(project(":pluginapi"))
    implementation(project(":kit"))
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
    androidTestImplementation("androidx.test:runner:1.6.2")
}
