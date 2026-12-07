plugins {
    id("com.android.application") version "9.4.1"
    // AGP 9 compiles Kotlin itself (built-in Kotlin 2.2.10); the Compose compiler plugin must match it.
    id("org.jetbrains.kotlin.plugin.compose") version "2.2.10"
}

android {
    namespace = "in.bipul.contacts"
    compileSdk = 37

    defaultConfig {
        // Never change: a different applicationId is a different app, so installs can't upgrade in place.
        applicationId = "in.bipul.contacts"
        minSdk = 26
        targetSdk = 37
        // CI passes -PversionCode / -PversionName from the release tag (1.2.3 -> 10203); local
        // builds use these defaults.
        versionCode = providers.gradleProperty("versionCode").map(String::toInt).getOrElse(1)
        versionName = providers.gradleProperty("versionName").getOrElse("1.0.0-dev")
    }

    signingConfigs {
        // CI decodes the stable keystore from the DEBUG_KEYSTORE_BASE64 secret and points
        // CONTACTS_KEYSTORE at it, so every release is signed with the same key (in-place upgrades).
        // Without it, release builds fall back to the local debug key so they still install.
        create("release") {
            val keystore = providers.environmentVariable("CONTACTS_KEYSTORE").orNull
            if (keystore != null) {
                storeFile = file(keystore)
                storePassword = providers.environmentVariable("CONTACTS_KEYSTORE_PASSWORD").getOrElse("android")
                keyAlias = providers.environmentVariable("CONTACTS_KEY_ALIAS").getOrElse("androiddebugkey")
                keyPassword = providers.environmentVariable("CONTACTS_KEY_PASSWORD").getOrElse("android")
            } else {
                initWith(getByName("debug"))
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.getByName("release")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    packaging {
        resources {
            // Kotlin reflection metadata; nothing in the app uses reflection.
            excludes += listOf("kotlin/**", "META-INF/*.kotlin_module", "META-INF/*.version", "DebugProbesKt.bin", "kotlin-tooling-metadata.json")
        }
    }

    dependenciesInfo {
        includeInApk = false
        includeInBundle = false
    }

    buildFeatures {
        compose = true
        // BuildConfig.VERSION_NAME is shown at the bottom of Settings.
        buildConfig = true
    }

    testOptions {
        unitTests.isIncludeAndroidResources = true
        // Robolectric's Android 16 sandbox reaches into JDK internals (FileDescriptor access).
        unitTests.all { it.jvmArgs("--add-exports=java.base/jdk.internal.access=ALL-UNNAMED") }
    }
}

dependencies {
    // 2026.09.00 (Compose 1.12, Material 3 1.4): the newest BOM that builds with compileSdk 37 as
    // released; Compose 1.13 needs the 37.1 platform.
    val composeBom = platform("androidx.compose:compose-bom:2026.09.00")
    implementation(composeBom)
    // Compose + Material 3 (Google Contacts' own design system), the activity glue for it
    // (setContent, back handling, file and photo pickers, permission requests), core KTX and
    // ExifInterface (to turn photos upright), and Google's authorization for Drive backups: no
    // database, network or image libraries.
    implementation("androidx.activity:activity-compose:1.13.0")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.core:core-ktx:1.19.1")
    implementation("androidx.exifinterface:exifinterface:1.4.2")
    // Google's account chooser and consent screen, and access tokens, for backups to the user's Google
    // Drive (its hidden app folder only). The Drive calls themselves are plain HTTPS (backup/DriveFiles.kt).
    implementation("com.google.android.gms:play-services-auth:22.0.0")

    testImplementation(composeBom)
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.18.1")
    testImplementation("androidx.compose.ui:ui-test-junit4")
    // Compose's test library brings Espresso 3.5, which can't drive input on Android 15+ under Robolectric.
    testImplementation("androidx.test.espresso:espresso-core:3.7.0")
    testImplementation("androidx.test:core:1.7.0")
    // Registers the empty activity Compose UI tests run in (debug builds only).
    debugImplementation(composeBom)
    debugImplementation("androidx.compose.ui:ui-test-manifest")
}
