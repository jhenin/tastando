pluginManagement { repositories { gradlePluginPortal(); mavenCentral() } }
dependencyResolutionManagement { repositories { mavenCentral() } }

rootProject.name = "music-touch"
include("core", "simulator")
