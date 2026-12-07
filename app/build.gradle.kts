import java.util.Properties

val localProperties = Properties()
val localPropertiesFile = rootProject.file("local.properties")
if (localPropertiesFile.exists()) {
    localPropertiesFile.inputStream().use { localProperties.load(it) }
}

fun getLocalProperty(key: String, defaultValue: String = ""): String {
    return localProperties.getProperty(key)
        ?: System.getenv(key)
        ?: defaultValue
}

plugins {
    id("com.android.application")
    id("com.google.gms.google-services")
}

android {
    namespace = "com.ifelse101.studentlocker"
    compileSdk = 35

    buildFeatures {
        buildConfig = true
    }

    defaultConfig {
        applicationId = "com.ifelse101.studentlocker"
        minSdk = 26
        targetSdk = 35
        versionCode = 1
        versionName = "1.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        val r2AccountId = getLocalProperty("R2_ACCOUNT_ID", "dffa4078e2e17175f3e87a40690877e6")
        val r2AccessKeyId = getLocalProperty("R2_ACCESS_KEY_ID", "4ae2cdc1dd9b71efe8d169234e72bcf0")
        val r2SecretAccessKey = getLocalProperty("R2_SECRET_ACCESS_KEY", "d4a3cca3802dd89edc075294018247339ad5057a04e52afe24a49dc436c0087f")
        val r2BucketName = getLocalProperty("R2_BUCKET_NAME", "student-locker")
        val r2PublicDomain = getLocalProperty("R2_PUBLIC_DOMAIN", "https://pub-3d3c6325d83f4c5b9b3657b9f4a37865.r2.dev")

        buildConfigField("String", "R2_ACCOUNT_ID", "\"$r2AccountId\"")
        buildConfigField("String", "R2_ACCESS_KEY_ID", "\"$r2AccessKeyId\"")
        buildConfigField("String", "R2_SECRET_ACCESS_KEY", "\"$r2SecretAccessKey\"")
        buildConfigField("String", "R2_BUCKET_NAME", "\"$r2BucketName\"")
        buildConfigField("String", "R2_PUBLIC_DOMAIN", "\"$r2PublicDomain\"")
    }

    buildTypes {
        release {
            isMinifyEnabled = false
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1,DEPENDENCIES,INDEX.LIST}"
        }
    }
}

dependencies {
    implementation(libs.activity.ktx)
    implementation(libs.appcompat)
    implementation(libs.constraintlayout)
    implementation(libs.material)
    testImplementation(libs.junit)
    androidTestImplementation(libs.espresso.core)
    androidTestImplementation(libs.ext.junit)

    implementation(platform("com.google.firebase:firebase-bom:35.0.0"))
    implementation("com.google.firebase:firebase-analytics")
    implementation("com.google.firebase:firebase-firestore")
    implementation("com.google.firebase:firebase-auth")
    implementation("com.google.firebase:firebase-storage")

    // Added dependencies for Settings, Preferences, Glide, and Credential Manager / Google Sign-In
    implementation("androidx.preference:preference:1.2.1")
    implementation("com.github.bumptech.glide:glide:4.16.0")
    implementation("androidx.credentials:credentials:1.3.0")
    implementation("androidx.credentials:credentials-play-services-auth:1.3.0")
    implementation("com.google.android.libraries.identity.googleid:googleid:1.1.1")

    // Cloudflare R2 Storage (S3-compatible AWS SDK for Android)
    implementation("com.amazonaws:aws-android-sdk-s3:2.81.1")
    implementation("com.amazonaws:aws-android-sdk-core:2.81.1")
}
