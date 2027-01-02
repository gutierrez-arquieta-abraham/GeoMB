import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    id("com.google.gms.google-services")
    id("com.google.firebase.crashlytics")   // cierres y errores atrapados → consola de Firebase
}

// Credenciales de Sonda (GTFS-realtime) para el respaldo de UnidadRtDirecto -- NUNCA en el repo
// (ver .gitignore: sonda.properties). Mismo patrón que key.properties para la firma de la app:
// un archivo local, fuera de git, con 2 líneas "sonda.usuario=..." / "sonda.senha=...". Si el
// archivo no existe (por defecto, en cualquier checkout nuevo), los campos quedan vacíos y
// UnidadRtDirecto simplemente no se activa -- nunca rompe la compilación ni el resto de la app.
val sondaProps = Properties().apply {
    val f = rootProject.file("sonda.properties")
    if (f.exists()) f.inputStream().use { load(it) }
}

android {
    namespace = "com.memegrados.GeoMB"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.memegrados.GeoMB"
        minSdk = 24
        targetSdk = 36
        versionCode = 33
        versionName = "1.8.2"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        buildConfigField("String", "SONDA_USUARIO", "\"${sondaProps.getProperty("sonda.usuario", "")}\"")
        buildConfigField("String", "SONDA_SENHA", "\"${sondaProps.getProperty("sonda.senha", "")}\"")
    }

    buildFeatures {
        buildConfig = true
    }

    // Maps API key por variante: la key compartida (AndroidManifest antes) quedó restringida en
    // Google Cloud Console a "Apps para Android" con el SHA-1 de Play App Signing (release) -- el
    // keystore de debug tiene OTRO SHA-1, así que debug necesita su PROPIA key (sin esa
    // restricción, o restringida al SHA-1 de debug) para que el mapa siga funcionando al compilar
    // localmente. Ver AndroidManifest.xml: <meta-data android:value="${mapsApiKey}">.
    buildTypes {
        debug {
            manifestPlaceholders["mapsApiKey"] = "AIzaSyBP-_aWAJWygVA33obzPPlhlyu1afgNV5g"
        }
        release {
            manifestPlaceholders["mapsApiKey"] = "AIzaSyBVWqLHPP_BgAX0y1qewGY98-zk00McoSo"
            isMinifyEnabled = true      // R8: optimiza y reduce el código
            isShrinkResources = true    // elimina recursos no usados (requiere minify)
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }
    // El modelo facial se lee tal cual desde assets (sin comprimir dentro del APK).
    androidResources {
        noCompress += "tflite"
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
}

dependencies {

    implementation(libs.appcompat)
    implementation(libs.material)
    implementation(libs.activity)
    implementation(libs.constraintlayout)
    implementation(libs.play.services.maps)
    implementation(libs.play.services.location)
    implementation(libs.play.services.ads)   // banner de AdMob (activity_main.xml: AdView adSize/adUnitId)

    // Firebase (login con Google + registro en Firestore)
    implementation(platform("com.google.firebase:firebase-bom:34.16.0"))
    implementation("com.google.firebase:firebase-auth")
    implementation("com.google.firebase:firebase-firestore")
    implementation("com.google.firebase:firebase-crashlytics")   // reportes de cierres (y no fatales de Blindaje)
    implementation("com.google.firebase:firebase-messaging")   // push (FCM): afectaciones y aviso de actualización
    implementation("com.google.android.gms:play-services-auth:21.2.0")

    // Traducción automática de la interfaz (motor de Google, sin conexión tras descargar modelo)
    implementation("com.google.mlkit:translate:17.0.3")
    // Lectura de la identificación oficial EN EL TELÉFONO (modelo incluido, sin red): verificación local.
    implementation("com.google.mlkit:text-recognition:16.0.1")
    // Confirmación facial LOCAL (obligatoria al verificar): cámara frontal en vivo (CameraX), detección
    // de rostro y prueba de vida (ML Kit, sin red) y comparación selfie↔foto de la identificación con
    // MobileFaceNet (LiteRT, modelo en assets). La imagen del rostro solo vive en memoria.
    implementation("com.google.mlkit:face-detection:16.1.7")
    implementation("com.google.ai.edge.litert:litert:1.4.2")
    implementation("androidx.camera:camera-camera2:1.4.2")
    implementation("androidx.camera:camera-lifecycle:1.4.2")
    implementation("androidx.camera:camera-view:1.4.2")
    // Tipo ListenableFuture de ProcessCameraProvider.getInstance(); Guava ya viene en tiempo de ejecución (Firestore).
    implementation("com.google.guava:guava:32.1.3-android")

    // Mini base de datos LOCAL (Room): recorridos, tiempos por estación, errores, búsquedas y
    // económicos favoritos. Se sincroniza a Firestore (usuarios/{uid}/...) cuando hay sesión y red.
    implementation("androidx.room:room-runtime:2.6.1")
    annotationProcessor("androidx.room:room-compiler:2.6.1")

    testImplementation(libs.junit)
    // org.json real (no el stub de android.jar, que lanza "not mocked" en unitTest puro) -- solo
    // para que RutasRepositoryParsearRutasTest pueda ejercitar JSONArray/JSONObject de verdad.
    testImplementation("org.json:json:20231013")
    androidTestImplementation(libs.ext.junit)
    androidTestImplementation(libs.espresso.core)
}
