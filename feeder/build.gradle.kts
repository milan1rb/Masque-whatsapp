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
        versionCode = 19
        versionName = "2.8"
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}
