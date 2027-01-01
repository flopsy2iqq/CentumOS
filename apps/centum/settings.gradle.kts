pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
    }
}
rootProject.name = "Centum"
include(":app", ":bar", ":pluginapi", ":kit", ":camera", ":sound", ":recorder", ":notes", ":clock", ":calculator", ":music", ":gallery", ":files", ":calendar")
