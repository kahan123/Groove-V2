import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
    alias(libs.plugins.hilt.android)
    alias(libs.plugins.androidx.room)
}

// Sign-in keys live in local.properties (not committed):
//   spotify.clientId=<Spotify app client ID>
val localProperties = Properties().apply {
    val file = rootProject.file("local.properties")
    if (file.exists()) file.inputStream().use { load(it) }
}
val spotifyClientId: String = localProperties.getProperty("spotify.clientId", "").trim()

val keystorePropertiesFile = rootProject.file("keystore.properties")
val keystoreProperties = Properties().apply {
    if (keystorePropertiesFile.exists()) {
        keystorePropertiesFile.inputStream().use { load(it) }
    }
}

android {
    namespace = "com.groove.music"
    compileSdk = 37

    defaultConfig {
        applicationId = "com.groove.music"
        minSdk = 26
        targetSdk = 35
        versionCode = 23
        versionName = "6.3.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        buildConfigField("String", "SPOTIFY_CLIENT_ID", "\"$spotifyClientId\"")
        // Instant push: values from app/google-services.json (Firebase). Without the file, push stays off.
        val firebase = readFirebaseConfig(file("google-services.json"))
        buildConfigField("String", "FIREBASE_APP_ID", "\"${firebase["appId"].orEmpty()}\"")
        buildConfigField("String", "FIREBASE_API_KEY", "\"${firebase["apiKey"].orEmpty()}\"")
        buildConfigField("String", "FIREBASE_PROJECT_ID", "\"${firebase["projectId"].orEmpty()}\"")
        buildConfigField("String", "FIREBASE_SENDER_ID", "\"${firebase["senderId"].orEmpty()}\"")
        // Redirect scheme for Spotify sign-in: the package name, so debug and release don't collide.
        manifestPlaceholders["oauthScheme"] = "com.groove.music"
    }

    flavorDimensions += "edition"
    productFlavors {
        create("prod") {
            dimension = "edition"
            isDefault = true
            buildConfigField("boolean", "IS_LAB_UI", "false")
        }
        create("lab") {
            dimension = "edition"
            applicationId = "com.groove.music.test"
            manifestPlaceholders["oauthScheme"] = "com.groove.music.test"
            buildConfigField("boolean", "IS_LAB_UI", "true")
        }
    }

    signingConfigs {
        if (keystorePropertiesFile.exists()) {
            create("release") {
                storeFile = file(keystoreProperties.getProperty("storeFile"))
                storePassword = keystoreProperties.getProperty("storePassword")
                keyAlias = keystoreProperties.getProperty("keyAlias")
                keyPassword = keystoreProperties.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        release {
            buildConfigField("String", "TEST_API", "\"\"")
            isMinifyEnabled = true
            isShrinkResources = true
            if (keystorePropertiesFile.exists()) {
                signingConfig = signingConfigs.getByName("release")
            }
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
        }
        debug {
            applicationIdSuffix = ".debug"
            manifestPlaceholders["oauthScheme"] = "com.groove.music.debug"
            // -Psmall shrinks it like a release, to test exactly that against a local server.
            isMinifyEnabled = project.hasProperty("small")
            if (project.hasProperty("small")) proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            // Testing against a server on this PC: ./gradlew assembleProdDebug -PgrooveApi=http://10.0.2.2:5190
            buildConfigField("String", "TEST_API", "\"${project.findProperty("grooveApi") ?: ""}\"")
        }
    }

    compileOptions {
        isCoreLibraryDesugaringEnabled = true
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    packaging {
        resources {
            excludes += setOf(
                "/META-INF/{AL2.0,LGPL2.1}",
                "META-INF/INDEX.LIST",
                "META-INF/io.netty.versions.properties",
            )
        }
    }

    testOptions {
        unitTests.isReturnDefaultValues = true
        unitTests.isIncludeAndroidResources = true
    }
}

room {
    schemaDirectory("$projectDir/schemas")
}

dependencies {
    // Draws screens to pictures on the computer, so they can be checked without a phone.
    testImplementation("org.robolectric:robolectric:4.16")
    testImplementation(platform(libs.androidx.compose.bom))
    testImplementation(libs.androidx.compose.ui.test.junit4)
    coreLibraryDesugaring(libs.desugar.jdk.libs)
    implementation(platform(libs.firebase.bom))
    implementation(libs.firebase.messaging)

    implementation(libs.androidx.core.ktx)
    implementation(libs.haze)
    implementation(libs.haze.blur)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.extended)
    implementation(libs.androidx.compose.animation)

    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.hilt.navigation.compose)

    implementation(libs.hilt.android)
    ksp(libs.hilt.compiler)

    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)

    implementation(libs.androidx.datastore.preferences)
    implementation(libs.androidx.palette)
    implementation(libs.androidx.work.runtime)

    implementation(libs.androidx.media3.exoplayer)
    implementation(libs.androidx.media3.session)
    implementation(libs.androidx.media3.datasource.okhttp)
    implementation(libs.androidx.media3.common)

    implementation(libs.coil.compose)
    implementation(libs.coil.network.okhttp)

    implementation(libs.ktor.client.core)
    implementation(libs.ktor.client.okhttp)
    implementation(libs.ktor.client.content.negotiation)
    implementation(libs.ktor.serialization.kotlinx.json)

    implementation(libs.okhttp)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.coroutines.guava)

    implementation(libs.newpipe.extractor)
    implementation(libs.play.services.auth)
    implementation(libs.androidx.browser)
    implementation(libs.jump3r)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)

    debugImplementation(libs.androidx.compose.ui.tooling)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
}


/** Reads the Android client's ids from Firebase's google-services.json (for com.groove.music). */
fun readFirebaseConfig(f: java.io.File): Map<String, String> {
    if (!f.exists()) return emptyMap()
    @Suppress("UNCHECKED_CAST")
    val root = groovy.json.JsonSlurper().parse(f) as Map<String, Any?>
    val info = root["project_info"] as? Map<String, Any?> ?: return emptyMap()
    val clients = (root["client"] as? List<Map<String, Any?>>).orEmpty()
    val client = clients.firstOrNull {
        ((it["client_info"] as? Map<String, Any?>)?.get("android_client_info") as? Map<String, Any?>)?.get("package_name") == "com.groove.music"
    } ?: clients.firstOrNull() ?: return emptyMap()
    val keys = (client["api_key"] as? List<Map<String, Any?>>).orEmpty()
    return mapOf(
        "appId" to ((client["client_info"] as? Map<String, Any?>)?.get("mobilesdk_app_id") as? String).orEmpty(),
        "apiKey" to (keys.firstOrNull()?.get("current_key") as? String).orEmpty(),
        "projectId" to (info["project_id"] as? String).orEmpty(),
        "senderId" to (info["project_number"] as? String).orEmpty(),
    )
}
