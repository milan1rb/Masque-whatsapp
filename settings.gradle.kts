pluginManagement {
    repositories { google(); mavenCentral(); gradlePluginPortal() }
}
dependencyResolutionManagement {
    repositories { google(); mavenCentral() }
}
rootProject.name = "WaMasque"

include(":kiwi")
include(":spotify")
include(":podcast")
include(":playlist")
