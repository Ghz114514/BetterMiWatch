plugins {
    id("com.android.application")
    kotlin("android")
}
android {
    namespace = "com.ghzzz.bmw.ql"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.ghzzz.bmw.ql"
        minSdk = 30
        targetSdk = 35
        // The 0.3.x transparent and frosted betas share this test batch for reversible updates.
        versionCode = 8
        versionName = "0.3.4"
    }

    // The two test APKs update one another. A different applicationId would
    // invalidate Xiaomi's stored component and invalidate the experiment.
    flavorDimensions += "distribution"
    productFlavors {
        create("standalone") {
            dimension = "distribution"
            versionNameSuffix = "-q"
            buildConfigField("boolean", "PROBE", "false")
        }
        create("probe") {
            dimension = "distribution"
            versionNameSuffix = "-a"
            buildConfigField("boolean", "PROBE", "true")
        }
    }
    buildFeatures { buildConfig = true }
    buildTypes {
        // Locally signed, compact test builds. Never ship the debug key as a release credential.
        create("beta") {
            initWith(getByName("release"))
            signingConfig = signingConfigs.getByName("debug")
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    testOptions {
        unitTests.isIncludeAndroidResources = true
        unitTests.all {
            it.maxHeapSize = "2g"
            it.systemProperty("robolectric.dependency.repo.url", "https://repo.maven.apache.org/maven2")
            val sandbox = rootProject.file(".buildenv/robolectric")
            it.doFirst { check(sandbox.isDirectory || sandbox.mkdirs()) }
            // Robolectric takes a file lock in user.home even for already cached Android jars.
            it.systemProperty("user.home", sandbox.absolutePath)
            it.systemProperty("maven.repo.local", sandbox.absolutePath)
            it.systemProperty("quicklaunch.frames", layout.buildDirectory.dir("frames").get().asFile.absolutePath)
        }
    }
    lint {
        abortOnError = true
        checkReleaseBuilds = true
    }
}
kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }
dependencies {
    implementation(project(":domain"))
    implementation("androidx.datastore:datastore:1.1.7")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
    implementation("androidx.customview:customview:1.1.0")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.14.1")
}
