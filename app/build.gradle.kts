import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("com.google.devtools.ksp")
}

// Informacja o wersji (Ustawienia → O aplikacji): hash commita (z „+zmiany”, gdy są niezacommitowane zmiany) i data budowy
fun gitOutput(vararg args: String): String = runCatching {
    val p = ProcessBuilder(listOf("git") + args).directory(rootProject.projectDir).redirectErrorStream(true).start()
    p.inputStream.bufferedReader().readText().trim().also { p.waitFor() }
}.getOrDefault("")
val gitHash: String = gitOutput("rev-parse", "--short", "HEAD").ifBlank { "nieznany" }
val gitDirty: Boolean = gitOutput("status", "--porcelain").isNotBlank()
val buildDate: String = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"))

android {
    namespace = "com.bioos"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.bioos.platform"
        minSdk = 29
        targetSdk = 36
        versionCode = 5
        versionName = "5.0.0-BIOGem-PRO"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        buildConfigField("String", "GIT_HASH", "\"$gitHash${if (gitDirty) "+zmiany" else ""}\"")
        buildConfigField("String", "BUILD_DATE", "\"$buildDate\"")
    }

    buildTypes {
        create("gpt") {
            initWith(getByName("debug"))
            applicationIdSuffix = ".gpt"
            versionNameSuffix = "-GPT"
            isDebuggable = false
            matchingFallbacks += "debug"
        }
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    testOptions {
        unitTests {
            isIncludeAndroidResources = true   // Robolectric: testy interfejsu (Compose) na JVM
            isReturnDefaultValues = true
        }
    }

    // Testy interfejsu (Compose) są JEDNYM zestawem źródeł: chodzą na JVM (Robolectric, `./gradlew test`) i na telefonie (`am instrument`, androidTest)
    sourceSets {
        getByName("test").java.srcDir("src/uiTests/java")
        getByName("androidTest").java.srcDir("src/uiTests/java")
    }
}

// Schematy Room (potrzebne do testów migracji) — wersjonowane w repozytorium.
ksp {
    arg("room.schemaLocation", "$projectDir/schemas")
}

dependencies {
    val roomVersion = "2.6.1"

    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation(platform("androidx.compose:compose-bom:2024.12.01"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")

    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
    implementation("androidx.security:security-crypto:1.1.0-alpha06")

    implementation("androidx.room:room-runtime:$roomVersion")
    implementation("androidx.room:room-ktx:$roomVersion")
    ksp("androidx.room:room-compiler:$roomVersion")

    // Zapasowa ścieżka przypomnień (obok AlarmManager); 2.7.0 = wersja dostępna offline w cache
    implementation("androidx.work:work-runtime:2.7.0")

    implementation("com.google.android.gms:play-services-location:21.3.0")
    implementation("org.osmdroid:osmdroid-android:6.1.18")


    // Skaner kodów kreskowych (V2-1): ML Kit w wersji WBUDOWANEJ (model w aplikacji, działa offline, bez Usług Google Play) + CameraX
    implementation("com.google.mlkit:barcode-scanning:17.3.0")
    // OCR etykiet: ML Kit Text Recognition, wersja łacińska WBUDOWANA (offline, bez Usług Google Play)
    implementation("com.google.mlkit:text-recognition:16.0.1")
    implementation("androidx.camera:camera-core:1.4.2")
    implementation("androidx.camera:camera-camera2:1.4.2")
    implementation("androidx.camera:camera-lifecycle:1.4.2")
    implementation("androidx.camera:camera-view:1.4.2")

    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("org.json:json:20240303")

    testImplementation("junit:junit:4.13.2")
    // Testy interfejsu (Compose) na telefonie: androidTest, baza w pamięci, atrapy modelu i sieci (patrz app/src/androidTest/README.md)
    androidTestImplementation(platform("androidx.compose:compose-bom:2024.12.01"))
    androidTestImplementation("androidx.compose.ui:ui-test-junit4")
    androidTestImplementation("androidx.test:runner:1.6.2")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
    testImplementation(platform("androidx.compose:compose-bom:2024.12.01"))
    testImplementation("androidx.compose.ui:ui-test-junit4")
    testImplementation("androidx.test:runner:1.6.2")
    testImplementation("androidx.test.ext:junit:1.2.1")
    testImplementation("org.robolectric:robolectric:4.16")
    // Testy migracji Room na JVM (czysty SQLite, bez Androida)
    testImplementation("org.xerial:sqlite-jdbc:3.46.1.3")
    testImplementation("org.json:json:20240303")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.9.0")
}
// Testy interfejsu (Compose) potrzebują aktywności z `ui-test-manifest` (tylko wariant debug): w wariancie release ich nie uruchamiamy
tasks.withType<Test>().configureEach {
    maxHeapSize = "3g"
    if (name == "testReleaseUnitTest") exclude("**/com/bioos/ui/*Tests.class")
}
