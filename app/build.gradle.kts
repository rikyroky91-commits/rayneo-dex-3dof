import java.security.MessageDigest

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

/**
 * Reti neurali troppo grandi per la repo: si scaricano compilando e si controlla l'impronta.
 * MiDaS v2.1 small (profondità, MIT) e MediaPipe Hand Landmarker (mani, Apache-2.0).
 */
val scaricaModello by tasks.registering {
    val dir = layout.buildDirectory.dir("modello")
    outputs.dir(dir)
    doLast {
        for ((nome, da, impronta) in listOf(
            Triple("midas_small.tflite", "https://github.com/isl-org/MiDaS/releases/download/v2_1/model_opt.tflite",
                "93d871071edff1218973ce25ee27ce95ccd20450c70a55e1b89efa3f5a772cdd"),
            Triple("hand_landmarker.task", "https://storage.googleapis.com/mediapipe-models/hand_landmarker/hand_landmarker/float16/1/hand_landmarker.task",
                "fbc2a30080c3c557093b5ddfc334698132eb341044ccee322ccf8bcf3607cde1"),
            Triple("face_detector.tflite", "https://storage.googleapis.com/mediapipe-models/face_detector/blaze_face_short_range/float16/1/blaze_face_short_range.tflite",
                "b4578f35940bf5a1a655214a1cce5cab13eba73c1297cd78e1a04c2380b0152f"),
        )) {
            val f = dir.get().file(nome).asFile
            f.parentFile.mkdirs()
            uri(da).toURL().openStream().use { i -> f.outputStream().use { i.copyTo(it) } }
            val sum = MessageDigest.getInstance("SHA-256").digest(f.readBytes()).joinToString("") { "%02x".format(it) }
            println("$nome $sum ${f.length()}")
            if (sum != impronta) {
                f.delete()
                throw GradleException("$nome diverso dal previsto: $sum")
            }
        }
    }
}
/** Licenza dell'app e delle parti di altri: devono viaggiare dentro all'APK. */
val copiaLicenze by tasks.registering(Copy::class) {
    from(rootProject.file("LICENSE.md")) { rename { "1 RayNeo Desk.md" } }
    from(rootProject.file("docs/THIRD-PARTY.md")) { rename { "2 Third-party components.md" } }
    from(rootProject.file("docs/licenses"))
    into(layout.buildDirectory.dir("avvisi/licenses"))
}
tasks.named("preBuild") { dependsOn(scaricaModello, copiaLicenze) }

val runNumber = (System.getenv("GITHUB_RUN_NUMBER") ?: "1").toInt()

android {
    namespace = "com.rayneodex"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.rayneodex"
        minSdk = 31
        targetSdk = 35
        // Cambia a ogni build: serve anche a Shizuku per riavviare il servizio aggiornato.
        versionCode = runNumber
        versionName = "0.1.$runNumber"
        // -Pabi=x86_64 solo per l'emulatore
        ndk { abiFilters += (findProperty("abi") as String?) ?: "arm64-v8a" }
    }

    signingConfigs {
        getByName("debug") {
            // Chiave di debug fissa (keystore/debug.keystore), così l'APK si aggiorna senza disinstallare.
            val ks = rootProject.file("keystore/debug.keystore")
            if (ks.exists()) {
                storeFile = ks
                storePassword = "android"
                keyAlias = "androiddebugkey"
                keyPassword = "android"
            }
        }
        // Chiave vera delle release: solo in CI, dai segreti della repo (mai nella repo).
        val releaseKs = System.getenv("RELEASE_KEYSTORE_FILE")
        if (releaseKs != null && file(releaseKs).exists()) {
            create("release") {
                storeFile = file(releaseKs)
                storeType = "pkcs12"
                storePassword = System.getenv("RELEASE_KEYSTORE_PASSWORD")
                keyAlias = System.getenv("RELEASE_KEY_ALIAS")
                keyPassword = System.getenv("RELEASE_KEYSTORE_PASSWORD")
            }
        }
    }

    buildTypes {
        getByName("debug") {
            signingConfig = signingConfigs.getByName("debug")
        }
        getByName("release") {
            isMinifyEnabled = false
            // senza la chiave vera (build locali, fork) si firma con quella di debug
            signingConfig = signingConfigs.findByName("release") ?: signingConfigs.getByName("debug")
        }
    }

    externalNativeBuild {
        cmake { path = file("src/main/cpp/CMakeLists.txt") }
    }

    sourceSets.getByName("main").assets.srcDir(layout.buildDirectory.dir("modello"))
    sourceSets.getByName("main").assets.srcDir(layout.buildDirectory.dir("avvisi"))
    androidResources { noCompress += "tflite" }
    packaging { resources.excludes += listOf("META-INF/versions/**", "META-INF/*.SF", "META-INF/*.DSA", "META-INF/*.RSA") }

    testOptions {
        unitTests.isIncludeAndroidResources = true
        // nel registro della CI serve sapere dove, non solo che cosa
        unitTests.all { it.testLogging { exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL } }
        // diario di una camminata vera da ricalcolare: vedi WalkReplay
        unitTests.all { t -> (findProperty("camminata") as String?)?.let { t.systemProperty("camminata", file(it).absolutePath) } }
        // punti veri di una prova dei pizzichi da ripassare in tutta la catena: vedi RealHandTest
        unitTests.all { t -> (findProperty("pizzichi") as String?)?.let { t.systemProperty("pizzichi", file(it).absolutePath) } }
        // diario delle mani da ripassare: vedi HandDiaryTest
        unitTests.all { t -> (findProperty("diario") as String?)?.let { t.systemProperty("diario", file(it).absolutePath) } }
    }

    buildFeatures {
        aidl = true
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }
}

dependencies {
    implementation("dev.rikka.shizuku:api:13.1.5")
    implementation("dev.rikka.shizuku:provider:13.1.5")
    implementation("org.lsposed.hiddenapibypass:hiddenapibypass:4.3")
    // avvio senza Shizuku: debug wireless del telefono stesso
    implementation("com.github.MuntashirAkon:libadb-android:3.1.1")
    implementation("org.conscrypt:conscrypt-android:2.5.3")
    // 3D dal 2D: rete per la profondità
    implementation("com.google.ai.edge.litert:litert:1.4.0")
    implementation("com.google.ai.edge.litert:litert-gpu:1.4.0")
    implementation("com.google.ai.edge.litert:litert-gpu-api:1.4.0")
    // 6DoF camminando: posizione del telefono nella stanza (termini di Google, vedi docs/THIRD-PARTY.md)
    implementation("com.google.ar:core:1.51.0")
    // siti XR: uno script nella pagina prima dei suoi
    implementation("androidx.webkit:webkit:1.12.1")
    // mani
    implementation("com.google.mediapipe:tasks-vision:0.10.26")
    testImplementation("junit:junit:4.13.2")
    // disegna le pagine senza telefono, per guardarle e per la pagina GitHub
    testImplementation("org.robolectric:robolectric:4.14.1")
    testImplementation("androidx.test:core:1.6.1")
}
