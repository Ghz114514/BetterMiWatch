plugins { id("com.android.application") }
android {
    namespace = "com.ghzzz.bmw.fixture"
    compileSdk = 35
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    defaultConfig {
        minSdk = 30
        targetSdk = 35
        versionCode = 7
        versionName = "1.2.3"
    }
}
// A separate UI target, never an app dependency.
androidComponents { beforeVariants(selector().withBuildType("release")) { it.enable = false } }
