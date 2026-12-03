plugins {
    id("com.android.application")
}

android {
    namespace = "com.perso.spotifyplaylist"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.perso.spotifyplaylist"
        minSdk = 26
        targetSdk = 34
        versionCode = 1
        versionName = "1.0"
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}
