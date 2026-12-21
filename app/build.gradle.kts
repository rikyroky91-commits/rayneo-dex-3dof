import java.security.MessageDigest

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

/** Rete MiDaS v2.1 small (MIT, 66 MB): troppo grande per la repo, si scarica compilando e si controlla l'impronta. */
val scaricaModello by tasks.registering {
    val out = layout.buildDirectory.file("modello/midas_small.tflite")
    outputs.file(out)
    doLast {
        val f = out.get().asFile
        f.parentFile.mkdirs()
        uri("https://github.com/isl-org/MiDaS/releases/download/v2_1/model_opt.tflite").toURL().openStream().use { i -> f.outputStream().use { i.copyTo(it) } }
        val sum = MessageDigest.getInstance("SHA-256").digest(f.readBytes()).joinToString("") { "%02x".format(it) }
        if (sum != "93d871071edff1218973ce25ee27ce95ccd20450c70a55e1b89efa3f5a772cdd") {
            f.delete()
            throw GradleException("modello di profondità diverso dal previsto: $sum")
        }
    }
}
tasks.named("preBuild") { dependsOn(scaricaModello) }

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
        ndk { abiFilters += "arm64-v8a" }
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
    androidResources { noCompress += "tflite" }
    packaging { resources.excludes += listOf("META-INF/versions/**", "META-INF/*.SF", "META-INF/*.DSA", "META-INF/*.RSA") }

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
    testImplementation("junit:junit:4.13.2")
}
