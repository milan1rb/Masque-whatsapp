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
        versionCode = 21
        versionName = "3.6"
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}
