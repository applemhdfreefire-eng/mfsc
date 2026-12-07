plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

val appVersionCode = providers.gradleProperty("APP_VERSION_CODE").orElse("1").get().toInt()
val appVersionName = providers.gradleProperty("APP_VERSION_NAME").orElse("1.0").get()

android {
    namespace = "com.fatema.billpad"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.fatema.billpad"
        minSdk = 23
        targetSdk = 35
        versionCode = appVersionCode
        versionName = appVersionName
    }

    signingConfigs {
        create("release") {
            storeType = "pkcs12"
            storeFile = providers.environmentVariable("ANDROID_KEYSTORE_PATH")
                .orNull
                ?.let { file(it) }
            storePassword = providers.environmentVariable("ANDROID_KEYSTORE_PASSWORD").orNull
            keyAlias = providers.environmentVariable("ANDROID_KEY_ALIAS").orNull
            keyPassword = providers.environmentVariable("ANDROID_KEY_PASSWORD").orNull
        }
    }

    buildTypes {
        getByName("release") {
            signingConfig = signingConfigs.getByName("release")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }
}
