plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    externalNativeBuild { cmake { path = file("src/main/cpp/CMakeLists.txt") } }
    buildTypes {
        // The phone, and for tests the emulator.
        release { ndk { abiFilters += "arm64-v8a" } }
        debug { ndk { abiFilters += listOf("arm64-v8a", "x86_64") } }
    }
}

dependencies {
    implementation(project(":kit"))
    implementation("com.google.zxing:core:3.5.3")
    testImplementation("junit:junit:4.13.2")
}
