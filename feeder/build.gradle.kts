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
        versionCode = 34
        versionName = "4.3"
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}
