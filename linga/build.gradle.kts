plugins {
    id("com.android.application")
}

android {
    namespace = "com.perso.lingamasque"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.perso.lingamasque"
        minSdk = 26
        targetSdk = 34
        versionCode = 7
        versionName = "1.6"
    }

    signingConfigs {
        getByName("debug") {
            // Clé fixe, commune à tous les modules : sans elle, chaque build de GitHub
            // signait avec une clé neuve et Android refusait l'installation par-dessus.
            storeFile = file("${rootDir}/debug.keystore")
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}
