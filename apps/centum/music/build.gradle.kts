plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

dependencies {
    implementation(project(":kit"))
    testImplementation("junit:junit:4.13.2")
}
