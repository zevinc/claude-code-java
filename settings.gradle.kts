/**
 * Gradle settings for Claude Code Java port
 * Claude Code Java 移植版的 Gradle 设置
 */
rootProject.name = "claude-code-java"

// Include all submodules
include(
    ":core",
    ":engine",
    ":tools",
    ":commands",
    ":services",
    ":ui",
    ":app",
    ":native"
)

// Plugin management
pluginManagement {
    repositories {
        gradlePluginPortal()
        mavenCentral()
    }
}

// Dependency resolution management
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.PREFER_SETTINGS)
    repositories {
        mavenCentral()
        maven("https://oss.sonatype.org/content/repositories/snapshots")
    }
}
