pluginManagement {
    repositories {
        google()
        maven("https://maven-central.storage-download.googleapis.com/maven2")
        mavenCentral()
        maven("https://repo1.maven.org/maven2")
        gradlePluginPortal()
    }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        maven("https://maven-central.storage-download.googleapis.com/maven2")
        mavenCentral()
        maven("https://repo1.maven.org/maven2")
        maven("https://jitpack.io")
    }
}

rootProject.name = "Spotui Music Player"
include(":app")
include(":spotify")
include(":innertube")

// Core & Extended Modules Library Suite (modules/app/libs)
include(":betterlyrics")
project(":betterlyrics").projectDir = file("modules/app/libs/betterlyrics")
include(":kugou")
project(":kugou").projectDir = file("modules/app/libs/kugou")
include(":lastfm")
project(":lastfm").projectDir = file("modules/app/libs/lastfm")
include(":lrclib")
project(":lrclib").projectDir = file("modules/app/libs/lrclib")
include(":paxsenix")
project(":paxsenix").projectDir = file("modules/app/libs/paxsenix")
include(":shazamkit")
project(":shazamkit").projectDir = file("modules/app/libs/shazamkit")
include(":simpmusic")
project(":simpmusic").projectDir = file("modules/app/libs/simpmusic")

 