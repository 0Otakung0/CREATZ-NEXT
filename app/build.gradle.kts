plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

val ciVersionCode = System.getenv("GITHUB_RUN_NUMBER")?.toIntOrNull() ?: 1
val ciVersionName = System.getenv("CREATZ_VERSION_NAME") ?: "0.1.$ciVersionCode"
val hasPersistentSigningKey = !System.getenv("CREATZ_KEYSTORE_PATH").isNullOrBlank()
val media3Version = "1.5.1"

val rustOutputDir = layout.buildDirectory.dir("generated/rustJniLibs")

android {
    sourceSets.getByName("main").jniLibs.srcDir(rustOutputDir)

    namespace = "com.creatz.music"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.creatz.music"
        ndk { abiFilters += listOf("arm64-v8a") }
        minSdk = 26
        targetSdk = 35
        versionCode = ciVersionCode
        versionName = ciVersionName
    }

    signingConfigs {
        create("ciStable") {
            val keystorePath = System.getenv("CREATZ_KEYSTORE_PATH")
            val storePasswordValue = System.getenv("CREATZ_KEYSTORE_PASSWORD")
            val keyAliasValue = System.getenv("CREATZ_KEY_ALIAS")
            val keyPasswordValue = System.getenv("CREATZ_KEY_PASSWORD")

            if (!keystorePath.isNullOrBlank()) {
                storeFile = file(keystorePath)
            }
            if (!storePasswordValue.isNullOrBlank()) {
                storePassword = storePasswordValue
            }
            if (!keyAliasValue.isNullOrBlank()) {
                keyAlias = keyAliasValue
            }
            if (!keyPasswordValue.isNullOrBlank()) {
                keyPassword = keyPasswordValue
            }
        }
    }

    buildTypes {
        getByName("debug") {
            // Keep Android's standard debug key for preview builds.
            // Use the persistent upload key only when all CI secrets were validated.
            if (hasPersistentSigningKey) {
                signingConfig = signingConfigs.getByName("ciStable")
            }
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
    }
}

val buildRustAndroid by tasks.registering(Exec::class) {
    val outputDir = rustOutputDir.get().asFile
    outputs.dir(outputDir)
    doFirst { outputDir.mkdirs() }
    commandLine(
        "cargo", "ndk", "-t", "arm64-v8a", "-o", outputDir.absolutePath,
        "build", "--release", "-p", "creatz-audio"
    )
    workingDir = rootProject.projectDir
}

tasks.named("preBuild").configure { dependsOn(buildRustAndroid) }

dependencies {
    implementation(platform("androidx.compose:compose-bom:2024.12.01"))
    implementation("androidx.activity:activity-compose:1.10.0")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("com.mpatric:mp3agic:0.9.1")
    implementation("io.github.adrielggmotion.beatweave:analysis:0.10.0")
    implementation("androidx.media3:media3-exoplayer:$media3Version")
    implementation("androidx.media3:media3-session:$media3Version")
    debugImplementation("androidx.compose.ui:ui-tooling")
    testImplementation("junit:junit:4.13.2")
}
