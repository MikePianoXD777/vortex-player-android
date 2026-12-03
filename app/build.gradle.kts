plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "com.vortexine.player"
    compileSdk = 37

    defaultConfig {
        // -Pcopia=mobile arma la copia para Vortexine Mobile: esa ROM trae la 1.6.1 de sistema, firmada con la
        // llave vieja que se perdió, y no deja quitarla ni instalar encima. La copia es otra app (otro paquete).
        val copia = (project.findProperty("copia") as String?) == "mobile"
        applicationId = if (copia) "com.vortexine.player.mobile" else "com.vortexine.player"
        manifestPlaceholders["nombreApp"] = if (copia) "Vortex Player 2.0" else "Vortex Player"
        buildConfigField("String", "APK_SUFIJO", if (copia) "\"-mobile.apk\"" else "\"\"")
        minSdk = 24          // Android 7.0 (lo pide el inicio de sesión de Google); casi todos los teléfonos en uso
        targetSdk = 37
        versionCode = 13
        versionName = "1.7.1"
        // De dónde se bajan las versiones nuevas (para probar: -PfuenteActualizaciones=http://10.0.2.2:8765/ultima.json)
        val fuente = (project.findProperty("fuenteActualizaciones") as String?)
            ?: "https://api.github.com/repos/MikePianoXD777/vortex-player-android/releases/latest"
        buildConfigField("String", "ACTUALIZACIONES", "\"$fuente\"")
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.getByName("debug")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
        isCoreLibraryDesugaringEnabled = true   // NewPipeExtractor usa java.time y más de Java 11
    }
    buildFeatures { compose = true; buildConfig = true }
    packaging { resources.excludes += setOf("META-INF/*.md", "META-INF/LICENSE*", "META-INF/NOTICE*") }
}


dependencies {
    val bom = platform("androidx.compose:compose-bom:2026.09.00")
    implementation(bom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.activity:activity-compose:1.13.0")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.11.0")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.11.0")
    implementation("androidx.core:core-ktx:1.19.1")

    implementation("androidx.media3:media3-exoplayer:1.11.1")
    implementation("androidx.media3:media3-session:1.11.1")

    implementation("com.github.TeamNewPipe:NewPipeExtractor:v0.26.5")
    implementation("com.squareup.okhttp3:okhttp:5.5.1")
    implementation("io.coil-kt.coil3:coil-compose:3.6.3")
    implementation("io.coil-kt.coil3:coil-network-okhttp:3.6.3")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.11.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-play-services:1.11.0")
    implementation("com.google.android.gms:play-services-auth:22.0.0")   // iniciar sesión con Google (Drive)
    implementation("androidx.work:work-runtime-ktx:2.12.0")              // sincronizar y actualizar en segundo plano
    coreLibraryDesugaring("com.android.tools:desugar_jdk_libs_nio:2.1.5")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20260814")
}
