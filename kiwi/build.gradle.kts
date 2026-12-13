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
        versionCode = 24
        versionName = "3.9"
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}
