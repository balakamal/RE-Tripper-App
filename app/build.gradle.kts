plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
}

val githubRepo: String = System.getenv("GITHUB_REPOSITORY")
    ?: (project.findProperty("TRIPPER_GITHUB_REPO") as? String)
    ?: "kamalthiruveedhula/RE-Tripper-App"

val ciRunNumber: Int = System.getenv("GITHUB_RUN_NUMBER")?.toIntOrNull() ?: 1

android {
    namespace = "com.tripperbridge"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.tripperbridge"
        minSdk = 34
        targetSdk = 35
        versionCode = ciRunNumber
        versionName = "1.0.$ciRunNumber"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    flavorDimensions += "distribution"
    productFlavors {
        create("offline") {
            dimension = "distribution"
            buildConfigField("boolean", "OTA_ENABLED", "false")
            buildConfigField("String", "GITHUB_REPO", "\"\"")
        }
        create("githubOta") {
            dimension = "distribution"
            applicationIdSuffix = ".ota"
            versionNameSuffix = "-ota"
            buildConfigField("boolean", "OTA_ENABLED", "true")
            buildConfigField("String", "GITHUB_REPO", "\"$githubRepo\"")
        }
    }

    signingConfigs {
        create("release") {
            val ksFile = file(System.getenv("TRIPPER_KEYSTORE_PATH") ?: "release.jks")
            if (ksFile.exists()) {
                storeFile = ksFile
                storePassword = System.getenv("TRIPPER_KEYSTORE_PASSWORD") ?: "tripperbridge"
                keyAlias = System.getenv("TRIPPER_KEY_ALIAS") ?: "tripperbridge"
                keyPassword = System.getenv("TRIPPER_KEY_PASSWORD") ?: "tripperbridge"
            }
        }
    }

    buildTypes {
        release {
            val ksFile = file(System.getenv("TRIPPER_KEYSTORE_PATH") ?: "release.jks")
            if (ksFile.exists()) {
                signingConfig = signingConfigs.getByName("release")
            }
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
        debug {
            isMinifyEnabled = false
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
        buildConfig = true
    }

    lint {
        abortOnError = true
        warningsAsErrors = false
        disable += setOf("GradleDependency", "NewerVersionAvailable", "AndroidGradlePluginVersion")
    }

    testOptions {
        unitTests.isIncludeAndroidResources = true
        unitTests.all {
            it.systemProperty("tripper.projectDir", projectDir.absolutePath)
        }
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.activity.compose)

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material3.window.size)
    implementation(libs.androidx.compose.material.icons)
    implementation(libs.androidx.navigation.compose)

    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.androidx.datastore.preferences)

    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)

    debugImplementation(libs.androidx.compose.ui.tooling)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.robolectric)
}
