plugins {
    id("com.android.application")
}

android {
    namespace = "com.perso.spotifymasque"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.perso.spotifymasque"
        minSdk = 26
        targetSdk = 34
        versionCode = 5
        versionName = "1.4"
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}
