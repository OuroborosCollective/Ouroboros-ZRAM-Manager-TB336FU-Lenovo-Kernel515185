plugins { id("com.android.application") }

android {
    namespace = "org.ouroboroscollective.ozm"
    compileSdk = 36

    defaultConfig {
        applicationId = "org.ouroboroscollective.ozm"
        minSdk = 36
        targetSdk = 36
        versionCode = 1
        versionName = "0.1.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    buildFeatures {
        aidl = true
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildTypes {
        debug {
            // The emulator instrumentation also exercises the same shrinking/R8 path
            // that the release build uses, without claiming a signed release runtime test.
            isMinifyEnabled = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
        release {
            isMinifyEnabled = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }

    lint {
        abortOnError = true
    }
}

dependencies {
    implementation(project(":core"))
    implementation("dev.rikka.shizuku:api:13.1.5")
    implementation("dev.rikka.shizuku:provider:13.1.5")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
    androidTestImplementation("androidx.test:core:1.7.0")
    androidTestImplementation("androidx.test:runner:1.7.0")
    androidTestImplementation("androidx.test.ext:junit:1.3.0")
    // Nur fuer R8 beim Test-APK: androidx.test verweist auf Error-Prone-Annotationen,
    // die sonst als fehlende Klassen gemeldet werden.
    androidTestImplementation("com.google.errorprone:error_prone_annotations:2.54.0")
}
