plugins {
    id("com.android.application")
}

android {
    namespace = "com.perso.kiwimasque"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.perso.kiwimasque"
        minSdk = 26
        targetSdk = 34
        versionCode = 13
        versionName = "2.8"
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}
