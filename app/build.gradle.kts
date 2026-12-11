import java.io.File

plugins {
  alias(libs.plugins.android.application)
  alias(libs.plugins.compose.compiler)
  alias(libs.plugins.kotlin.serialization)
}

android {
  namespace = "com.saviocsta.inklens"
  compileSdk = 36

  defaultConfig {
    applicationId = "com.saviocsta.inklens"
    minSdk = 30
    targetSdk = 35
    versionCode = 1
    versionName = "1.0.0"

    testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

    ndk {
      // Celulares Android físicos (remove libs de emulador x86/x86_64 para economizar ~58 MB)
      abiFilters += listOf("arm64-v8a", "armeabi-v7a")
    }
  }

  signingConfigs {
    create("release") {
      val ksPath = System.getenv("INKLENS_KEYSTORE_PATH")
        ?: (project.findProperty("inklens.keystore.path") as String?)
      if (!ksPath.isNullOrBlank() && File(ksPath).exists()) {
        storeFile = File(ksPath)
        storePassword = System.getenv("INKLENS_KEYSTORE_PASSWORD")
          ?: (project.findProperty("inklens.keystore.password") as String?)
        keyAlias = System.getenv("INKLENS_KEY_ALIAS")
          ?: (project.findProperty("inklens.key.alias") as String?)
        keyPassword = System.getenv("INKLENS_KEY_PASSWORD")
          ?: (project.findProperty("inklens.key.password") as String?)
      }
    }
  }

  buildTypes {
    release {
      isMinifyEnabled = true
      isShrinkResources = true
      proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
      val releaseSigning = signingConfigs.getByName("release")
      signingConfig = if (releaseSigning.storeFile != null) {
        releaseSigning
      } else {
        signingConfigs.getByName("debug")
      }
    }
  }

  compileOptions {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
  }

  buildFeatures {
    compose = true
    aidl = false
    buildConfig = true
    shaders = false
  }

  packaging {
    resources {
      excludes += "/META-INF/{AL2.0,LGPL2.1}"
    }
  }
}

kotlin {
  jvmToolchain(17)
}

dependencies {
  val composeBom = platform(libs.androidx.compose.bom)
  implementation(composeBom)
  androidTestImplementation(composeBom)

  // Core Android & Coroutines
  implementation(libs.androidx.core.ktx)
  implementation(libs.androidx.lifecycle.runtime.ktx)
  implementation(libs.androidx.activity.compose)
  implementation(libs.kotlinx.coroutines.android)
  implementation(libs.kotlinx.coroutines.play.services)

  // Arch Components
  implementation(libs.androidx.lifecycle.runtime.compose)
  implementation(libs.androidx.lifecycle.viewmodel.compose)

  // Compose UI
  implementation(libs.androidx.compose.ui)
  implementation(libs.androidx.compose.ui.tooling.preview)
  implementation(libs.androidx.compose.material3)
  implementation(libs.androidx.compose.material.icons.extended)

  // ML Kit On-Device OCR (Latim, Coreano, Japonês, Chinês) + Tradução + Detecção de Idioma
  implementation(libs.mlkit.text.recognition)
  implementation(libs.mlkit.text.recognition.korean)
  implementation(libs.mlkit.text.recognition.japanese)
  implementation(libs.mlkit.text.recognition.chinese)
  implementation(libs.mlkit.translate)
  implementation(libs.mlkit.language.id)

  // Tooling
  debugImplementation(libs.androidx.compose.ui.tooling)
  debugImplementation(libs.androidx.compose.ui.test.manifest)

  // Tests
  testImplementation(libs.junit)
  testImplementation(libs.kotlinx.coroutines.test)
  androidTestImplementation(libs.androidx.compose.ui.test.junit4)
  androidTestImplementation(libs.androidx.test.core)
  androidTestImplementation(libs.androidx.test.ext.junit)
  androidTestImplementation(libs.androidx.test.runner)
  androidTestImplementation(libs.androidx.test.espresso.core)
}
