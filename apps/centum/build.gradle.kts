import com.android.build.api.dsl.ApplicationExtension
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.tasks.KotlinCompile

plugins {
    id("com.android.application") version "8.7.3" apply false
    id("com.android.library") version "8.7.3" apply false
    id("org.jetbrains.kotlin.android") version "2.0.21" apply false
}

// What the apps of the set have in common. Centum itself and its part for SystemUI have their own files.
val set = setOf("camera", "sound", "recorder", "notes", "clock", "calculator", "music", "gallery", "files", "calendar")

subprojects {
    if (name !in set) return@subprojects
    plugins.withId("com.android.application") {
        extensions.configure<ApplicationExtension> {
            namespace = "org.centumos.$name"
            compileSdk = 35
            defaultConfig {
                applicationId = "org.centumos.$name"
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
                    proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
                }
            }
            compileOptions {
                sourceCompatibility = JavaVersion.VERSION_17
                targetCompatibility = JavaVersion.VERSION_17
            }
            lint {
                error += listOf("MissingTranslation", "ExtraTranslation")
                abortOnError = true
            }
        }
    }
    tasks.withType<KotlinCompile>().configureEach { compilerOptions { jvmTarget.set(JvmTarget.JVM_17) } }
}
