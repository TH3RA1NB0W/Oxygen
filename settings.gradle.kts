pluginManagement {
    repositories {
        gradlePluginPortal()
        maven("https://maven.architectury.dev/")
        maven("https://maven.fabricmc.net")
        maven("https://maven.minecraftforge.net/")
        maven("https://repo.essential.gg/repository/maven-public/")
        maven("https://repo.spongepowered.org/repository/maven-public/")
        maven("https://jitpack.io/")
    }
    resolutionStrategy {
        eachPlugin {
            if (requested.id.id == "gg.essential.loom") {
                useModule("gg.essential:architectury-loom:${requested.version}")
            }
        }
    }
    val props = java.util.Properties().apply {
        java.io.File(settingsDir, "gradle.properties").inputStream().use { load(it) }
    }
    plugins {
        id("org.jetbrains.kotlin.jvm") version props.getProperty("kotlin_version")
        id("org.jetbrains.kotlin.plugin.compose") version props.getProperty("kotlin_version")
    }
}

rootProject.name = "Oxygen"
