plugins { id("com.android.application") }
android {
    namespace = "com.ghzzz.bmw.hostfixture"
    compileSdk = 35
    defaultConfig { minSdk = 34; targetSdk = 35; versionCode = 1; versionName = "1" }
    sourceSets["main"].java.srcDirs("../native/protocol", "../native/host")
    sourceSets["main"].java.srcDir(rootProject.layout.buildDirectory.dir("generated/settingsGuard"))
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}
tasks.named("preBuild") { dependsOn(rootProject.tasks.named("prepareSettingsGuard")) }
dependencies { testImplementation("junit:junit:4.13.2") }
