import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

// Clave de firma fija, fuera del repo: la ruta a un .properties (storeFile, storePassword, keyAlias, keyPassword)
// sale de la propiedad wolFirma (~/.gradle/gradle.properties) o de la variable WOL_FIRMA. Sin ella, firma con debug.
val firma: Properties? = ((findProperty("wolFirma") as String?) ?: System.getenv("WOL_FIRMA"))
    ?.let { file(it) }
    ?.takeIf { it.isFile }
    ?.let { f -> Properties().apply { f.inputStream().use { load(it) } } }

android {
    namespace = "com.jfedele.wol"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.jfedele.wol"
        minSdk = 26
        targetSdk = 35
        versionCode = 16
        versionName = "2.3.2"
    }

    signingConfigs {
        if (firma != null) {
            create("fija") {
                storeFile = file(firma.getProperty("storeFile"))
                storePassword = firma.getProperty("storePassword")
                keyAlias = firma.getProperty("keyAlias")
                keyPassword = firma.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
            // Los releases publicados van con la clave fija: Android no instala una actualización firmada con otra.
            signingConfig = signingConfigs.findByName("fija") ?: signingConfigs.getByName("debug")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    buildFeatures { compose = true }
    testOptions {
        unitTests.isIncludeAndroidResources = true
        unitTests.all {
            it.systemProperty("roborazzi.test.record", "true")
            it.systemProperty("robolectric.dependency.repo.url", "https://maven-central.storage-download.googleapis.com/maven2/")
        }
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2025.05.01")
    implementation(composeBom)
    implementation("androidx.core:core-ktx:1.16.0")
    implementation("androidx.activity:activity-compose:1.10.1")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.9.0")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.9.0")
    // Escáner de QR de Google Play Services: no pide permiso de cámara y no suma el modelo al APK.
    implementation("com.google.android.gms:play-services-code-scanner:16.1.0")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")
    implementation("androidx.work:work-runtime-ktx:2.10.1")
    // QR de las invitaciones (sólo genera; el mismo que usa la Central).
    implementation("com.google.zxing:core:3.5.3")
    // Bloqueo con huella, rostro o el PIN del celular.
    implementation("androidx.biometric:biometric:1.1.0")
    // biometric 1.1.0 trae fragment 1.2.5; registerForActivityResult en una FragmentActivity (el PIN del celular
    // cuando la huella no libera la llave) necesita 1.3.0 o posterior para recibir el resultado.
    implementation("androidx.fragment:fragment-ktx:1.8.5")
    implementation(project(":camaras"))
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.14.1")
    testImplementation("io.github.takahirom.roborazzi:roborazzi:1.43.0")
    testImplementation("io.github.takahirom.roborazzi:roborazzi-compose:1.43.0")
    testImplementation("androidx.compose.ui:ui-test-junit4")
    testImplementation("androidx.test.ext:junit:1.2.1")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
}
