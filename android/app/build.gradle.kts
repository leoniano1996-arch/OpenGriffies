plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "website.ctrlaltorion.opengriffies"
    compileSdk = 35

    defaultConfig {
        applicationId = "website.ctrlaltorion.opengriffies"
        minSdk = 26
        targetSdk = 35
        versionCode = 6
        versionName = "0.4.0"
    }

    // Environment variables take precedence over Gradle properties.
    fun signingValue(name: String): String? =
        System.getenv(name)?.takeIf { it.isNotEmpty() }
            ?: providers.gradleProperty(name).orNull?.takeIf { it.isNotEmpty() }

    val releaseKeystore = signingValue("OPENGRIFFIES_KEYSTORE")?.let { file(it) }
    val releaseStorePassword = signingValue("OPENGRIFFIES_KEYSTORE_PASSWORD")
    val releaseKeyPassword = signingValue("OPENGRIFFIES_KEY_PASSWORD")
    val hasReleaseKeystore = releaseKeystore?.isFile == true &&
        releaseStorePassword != null && releaseKeyPassword != null

    signingConfigs {
        if (hasReleaseKeystore) {
            create("release") {
                storeFile = releaseKeystore
                storePassword = releaseStorePassword
                keyAlias = "opengriffies"
                keyPassword = releaseKeyPassword
            }
        }
    }

    flavorDimensions += "store"
    productFlavors {
        create("standard") {
            dimension = "store"
            if (!hasReleaseKeystore) {
                signingConfig = signingConfigs.getByName("debug")
            }
        }
        create("fdroid") {
            dimension = "store"
            // Separate app: installs next to the normal build. App name is in src/fdroid/res.
            applicationIdSuffix = ".fdroid"
            versionNameSuffix = "-fdroid"
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            // No keystore here (for example on the F-Droid build server): the F-Droid flavor
            // stays unsigned so F-Droid can sign it. The standard flavor falls back to debug signing.
            signingConfig = if (hasReleaseKeystore) signingConfigs.getByName("release") else null
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
    buildFeatures {
        compose = true
    }
    testOptions {
        unitTests.isIncludeAndroidResources = true
    }
    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2024.12.01"))
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-core")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
    implementation("io.coil-kt:coil-compose:2.7.0")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.14.1")
    testImplementation(platform("androidx.compose:compose-bom:2024.12.01"))
    testImplementation("androidx.compose.ui:ui-test-junit4")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
}
