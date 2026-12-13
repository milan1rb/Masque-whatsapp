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
        versionCode = 28
        versionName = "4.3"
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}
