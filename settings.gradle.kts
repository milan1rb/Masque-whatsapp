pluginManagement {
    repositories { google(); mavenCentral(); gradlePluginPortal() }
}
dependencyResolutionManagement {
    repositories { google(); mavenCentral() }
}
rootProject.name = "WaMasque"

include(":kiwi")
include(":podcast")
include(":playlist")
include(":tgs")

include(":feeder")

include(":couleur")

include(":meta")

include(":linga")

include(":sauvegarde")
