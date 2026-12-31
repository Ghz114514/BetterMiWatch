plugins { id("com.android.application") }
android {
    namespace = "com.ghzzz.bmw.hostfixture"
    compileSdk = 35
    defaultConfig { minSdk = 34; targetSdk = 35; versionCode = 2; versionName = "ql-host-1" }
    // Compile both real sets of row binders into the SDK test process only.
    sourceSets["main"].java.srcDirs(
        "../quicklaunch/native/protocol", "../quicklaunch/native/host",
        "../manager/native/protocol", "../manager/native/host"
    )
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}
