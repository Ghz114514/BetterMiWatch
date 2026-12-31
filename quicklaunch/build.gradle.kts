import java.security.MessageDigest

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
        // Both flavors and the local rollback builds use the same upgrade slot.
        versionCode = 12
        versionName = "0.3.8"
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
        create("lsposed") {
            initWith(getByName("beta"))
            // AGP 8.7 initWith does not copy the resource shrinker setting.
            isShrinkResources = true
            versionNameSuffix = "-lsposed"
            proguardFile("src/lsposed/keep.pro")
        }
        create("lab") {
            initWith(getByName("debug"))
            applicationIdSuffix = ".lab"
            versionNameSuffix = "-lab"
        }
    }
    listOf("lsposed", "lab", "testDebug").forEach {
        sourceSets.getByName(it).java.srcDirs("native/protocol", "src/bridge/kotlin")
    }
    sourceSets.getByName("lsposed").java.srcDir("native/host")
    sourceSets.getByName("testDebug").java.srcDirs("native/host", "src/lsposed/java/com/ghzzz/bmw/ql/identity")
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
    // No framework implementation in any APK. The supplied API is checked before compilation.
    add("lsposedCompileOnly", files(rootProject.file(".buildenv/native014/api-82.jar")))
    implementation(project(":domain"))
    implementation("androidx.datastore:datastore:1.1.7")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
    implementation("androidx.customview:customview:1.1.0")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.14.1")
}

val verifyHookSdk by tasks.registering {
    val sdk = rootProject.file(".buildenv/native014/api-82.jar")
    inputs.file(sdk)
    doLast {
        val hash = MessageDigest.getInstance("SHA-256").digest(sdk.readBytes())
        check(hash.joinToString("") { "%02X".format(it) } ==
            "F48C635F1C7469FDEC0E00AD2EA0B7A6B2F5B55065784A35B7CA3A84615E8E25") {
            "Use the original compile-only Xposed API 82 jar."
        }
    }
}
tasks.matching { it.name.startsWith("pre") && it.name.endsWith("LsposedBuild") }
    .configureEach { dependsOn(verifyHookSdk) }
