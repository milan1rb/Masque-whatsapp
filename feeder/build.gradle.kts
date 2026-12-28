plugins {
    id("com.android.application")
}

android {
    namespace = "com.perso.feedermasque"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.perso.feedermasque"
        minSdk = 26
        targetSdk = 34
        versionCode = 23
        versionName = "3.2"
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}
