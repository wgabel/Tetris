plugins { id("com.android.application"); id("org.jetbrains.kotlin.android") }
android {
    namespace = "com.example.blockfall"
    compileSdk = 35
    defaultConfig {
        applicationId = "com.example.blockfall"
        minSdk = 23
        targetSdk = 34
        versionCode = 8
        versionName = "1.5.1"
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    // MediaPlayer reads resources by file descriptor, so both formats must be stored.
    androidResources { noCompress += listOf("ogg", "wav") }
    sourceSets.getByName("test").java.srcDir("../tests")
}

dependencies { testImplementation("junit:junit:4.13.2") }
