plugins { id("com.android.application"); id("org.jetbrains.kotlin.android") }
android {
    namespace = "app.papertrail.journal"
    compileSdk = 35
    buildToolsVersion = "35.0.0"
    useLibrary("android.test.runner", false)
    useLibrary("android.test.base", false)
    useLibrary("android.test.mock", false)
    defaultConfig { applicationId = "app.papertrail.journal"; minSdk = 26; targetSdk = 35; versionCode = 4; versionName = "1.3"; testInstrumentationRunner = "android.test.InstrumentationTestRunner"
        // Optional smaller phone build; omitted means the unchanged universal APK.
        providers.gradleProperty("papertrailAbis").orNull?.let { value ->
            val selected = value.split(",").map { it.trim() }.filter { it.isNotEmpty() }
            require(selected.isNotEmpty() && selected.all { it in setOf("arm64-v8a", "armeabi-v7a", "x86", "x86_64") }) { "Unsupported papertrailAbis value" }
            ndk { abiFilters.addAll(selected) }
        }
    }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    kotlinOptions { jvmTarget = "17" }
    testOptions { unitTests.isReturnDefaultValues = true; unitTests.isIncludeAndroidResources = true }
    lint { abortOnError = true }
}
dependencies { implementation("com.google.mlkit:digital-ink-recognition:19.0.0"); testImplementation("junit:junit:4.13.2"); testImplementation("org.robolectric:robolectric:4.14.1"); testImplementation("org.json:json:20240303") }

tasks.withType<Test>().configureEach {
    systemProperty("user.home", layout.buildDirectory.dir("test-home").get().asFile.apply { mkdirs() }.absolutePath)
    systemProperty("robolectric.dependency.repo.url", "https://repo.maven.apache.org/maven2")
    listOf("http.proxyHost", "http.proxyPort", "https.proxyHost", "https.proxyPort").forEach { name ->
        System.getProperty(name)?.let { systemProperty(name, it) }
    }
}
