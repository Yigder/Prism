pluginManagement { repositories { gradlePluginPortal(); google(); mavenCentral() } }
dependencyResolutionManagement { repositories { google(); mavenCentral(); maven("https://jitpack.io") } }
rootProject.name = "PrismGlassDesktop"
include(":shared")
project(":shared").projectDir = file("../shared")
