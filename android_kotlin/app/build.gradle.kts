import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "io.github.gimi34.nomada"
    compileSdk = 36

    defaultConfig {
        // Otro id que la versión PySide: las dos se pueden tener instaladas mientras se prueba
        applicationId = "io.github.gimi34.nomada.nativo"
        minSdk = 26
        targetSdk = 36
        versionCode = 2
        versionName = "0.2.0"
    }

    buildTypes {
        release {
            // Compose va mucho más fluido optimizado; se firma con la clave de depuración para instalarlo
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
            signingConfig = signingConfigs.getByName("debug")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures { compose = true; buildConfig = true }
    testOptions { unitTests.isReturnDefaultValues = true }  // las pruebas tocan Media3, que lee android.*
}

kotlin {
    compilerOptions { jvmTarget.set(JvmTarget.JVM_17) }
}

dependencies {
    val media3 = "1.11.2"
    implementation("androidx.media3:media3-exoplayer:$media3")
    implementation("androidx.media3:media3-session:$media3")

    // Las últimas versiones (Compose 1.12+, core 1.19+, lifecycle 2.11+, Coil 3.6+) piden AGP 9.1 y
    // la plataforma 37: estas son las más nuevas que van con AGP 8.13 y la plataforma 36
    val compose = "1.11.4"
    implementation("androidx.compose.ui:ui:$compose")
    implementation("androidx.compose.foundation:foundation:$compose")
    implementation("androidx.compose.material3:material3:1.4.0")
    implementation("androidx.compose.material:material-icons-extended:1.7.8")
    implementation("androidx.activity:activity-compose:1.13.1")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.10.0")
    implementation("androidx.core:core-ktx:1.18.0")
    implementation("androidx.palette:palette:1.0.0")
    // Instala los perfiles precompilados de Compose también en los APK instalados a mano: sin él,
    // las primeras animaciones corren sin compilar y dan tirones
    implementation("androidx.profileinstaller:profileinstaller:1.4.1")
    implementation("io.coil-kt.coil3:coil-compose:3.5.0")

    // Pruebas del proceso de audio (audio/*.kt), en el ordenador: gradle testReleaseUnitTest
    testImplementation("junit:junit:4.13.2")
}
