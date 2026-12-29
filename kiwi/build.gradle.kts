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
        versionCode = 35
        versionName = "5.4"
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
