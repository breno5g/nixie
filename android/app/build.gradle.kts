plugins {
    id("com.android.application")
}

android {
    namespace = "dev.breno5g.aovivo"
    compileSdk = 36

    defaultConfig {
        applicationId = "dev.breno5g.aovivo"
        minSdk = 31
        targetSdk = 36
        versionCode = 1
        versionName = "0.1"
    }
}

dependencies {
    testImplementation("junit:junit:4.13.2")
}
