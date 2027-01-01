import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
}

android {
    namespace = "app.letsdive"
    compileSdk = 36
    buildToolsVersion = "35.0.0"

    defaultConfig {
        // Permanent application identity: changing it would break
        // update-in-place for every installed copy.
        applicationId = "app.letsdive"
        minSdk = 26
        targetSdk = 36
        versionCode = 21
        versionName = "1.7.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        vectorDrawables { useSupportLibrary = true }
    }

    // STABLE SIGNING (Phase 13.3): one persistent keystore signs BOTH
    // debug and release, forever. Root cause of update conflicts: the
    // ephemeral Android debug keystore was regenerated between builds, so
    // each APK had a different certificate and Android refused to update
    // over the installed app. The keystore + passwords live OUTSIDE this
    // repo (default ~/workspace/letsdive-signing/, gitignored patterns
    // also cover *.keystore/*.jks/keystore.properties) and must NEVER be
    // committed. Override location with -PletsdiveSigningProperties=<path>
    // or env LETSDIVE_SIGNING_PROPERTIES. See docs/SIGNING.md.
    val signingPropsPath = (findProperty("letsdiveSigningProperties") as String?)
        ?: System.getenv("LETSDIVE_SIGNING_PROPERTIES")
        // Default: sibling of the project checkout (outside the repo).
        // (user.home is unreliable here — the build JVM may run as root.)
        ?: rootProject.file("../letsdive-signing/signing.properties").absolutePath
    val signingPropsFile = file(signingPropsPath)
    val signingProps = Properties().apply {
        if (signingPropsFile.exists()) {
            signingPropsFile.inputStream().use { load(it) }
        }
    }
    val signingStoreFile = signingProps.getProperty("storeFile")?.let { file(it) }
    val hasStableSigning = signingStoreFile?.exists() == true &&
        signingProps.getProperty("storePassword") != null &&
        signingProps.getProperty("keyAlias") != null &&
        signingProps.getProperty("keyPassword") != null
    // Build guard: a release build without the stable key would break the
    // update path, so fail loudly instead of silently shipping unsigned
    // or debug-signed. Debug builds warn and fall back to the ephemeral
    // debug key (such APKs will NOT update over stable-signed installs).
    val wantsRelease = gradle.startParameter.taskNames.any {
        it.contains("Release", ignoreCase = true)
    }
    if (!hasStableSigning && wantsRelease) {
        throw GradleException(
            "LETSDIVE stable signing properties not found at $signingPropsPath. " +
            "Release builds must use the persistent keystore (docs/SIGNING.md); " +
            "refusing to produce an unsigned/differently-signed release."
        )
    }
    if (!hasStableSigning) {
        logger.warn(
            "WARNING: LETSDIVE stable signing properties not found at " +
            "$signingPropsPath — debug APK will use the ephemeral debug key " +
            "and will NOT update over stable-signed installs."
        )
    }

    signingConfigs {
        if (hasStableSigning) {
            create("stable") {
                storeFile = signingStoreFile
                storePassword = signingProps.getProperty("storePassword")
                keyAlias = signingProps.getProperty("keyAlias")
                keyPassword = signingProps.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            if (hasStableSigning) {
                signingConfig = signingConfigs.getByName("stable")
            }
        }
        debug {
            // StrictMode is enabled in LetsdiveApplication for debug only.
            isMinifyEnabled = false
            if (hasStableSigning) {
                signingConfig = signingConfigs.getByName("stable")
            }
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlin {
        compilerOptions {
            jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
        }
    }
    buildFeatures { compose = true }
    // Room schema export: committed schemas make every future
    // migration reviewable and testable (additive-only rule).
    ksp { arg("room.schemaLocation", "$projectDir/schemas") }
    packaging { resources { excludes += "/META-INF/{AL2.0,LGPL2.1}" } }
    lint { abortOnError = true; warningsAsErrors = false }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.core)
    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.shizuku.api)
    implementation(libs.shizuku.provider)
    testImplementation(libs.junit)
}
