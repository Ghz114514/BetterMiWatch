import java.security.MessageDigest

plugins {
    id("com.android.application")
    kotlin("android")
}

val homeProbe = providers.gradleProperty("managerHomeProbe").orNull == "true"
val homeExperiment = homeProbe && providers.gradleProperty("managerHomeExperiment").orNull == "true"
val homeClickTrace = homeExperiment && providers.gradleProperty("managerHomeClickTrace").orNull == "true"
val homeReloadUi = homeClickTrace && providers.gradleProperty("managerHomeReloadUi").orNull == "true"
val homeMulti = homeReloadUi && providers.gradleProperty("managerHomeMulti").orNull == "true"

android {
    namespace = "com.ghzzz.bmw.m"
    compileSdk = 35
    defaultConfig {
        applicationId = "com.ghzzz.bmw.m"
        minSdk = 30
        targetSdk = 35
        versionCode = 10
        versionName = if (homeMulti) "0.1.24-experimental" else if (homeReloadUi) "0.1.16-experimental" else if (homeClickTrace) "0.1.15-experiment-probe" else if (homeExperiment) "0.1.14-experimental" else if (homeProbe) "0.1.13-probe" else "0.1.9"
        buildConfigField("boolean", "SETTINGS_ENTRY", "false")
        buildConfigField("boolean", "HOME_PROBE", "false")
        buildConfigField("boolean", "HOME_EXPERIMENT", "false")
        buildConfigField("boolean", "HOME_CLICK_TRACE", "false")
        buildConfigField("boolean", "HOME_RELOAD_UI", "false")
        buildConfigField("boolean", "HOME_MULTI", "false")
        buildConfigField("boolean", "ROOT_RELOAD", "false")
        buildConfigField("String", "ROOT_HELPER_SHA256", "\"\"")
    }
    buildFeatures { buildConfig = true }
    buildTypes {
        debug {
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
            val settings = providers.gradleProperty("fixtureSettings").orNull == "true"
            buildConfigField("boolean", "FIXTURE_SETTINGS", settings.toString())
        }
        create("beta") {
            initWith(getByName("release"))
            signingConfig = signingConfigs.getByName("debug")
            versionNameSuffix = "-beta"
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
        }
        create("lsposed") {
            initWith(getByName("beta"))
            versionNameSuffix = "-lsposed"
            buildConfigField("boolean", "SETTINGS_ENTRY", "true")
            proguardFile("src/lsposed/keep.pro")
            manifestPlaceholders["moduleDescription"] = if (homeProbe) "@string/home_probe_description" else "@string/settings_module_description"
            if (homeProbe) {
                buildConfigField("boolean", "HOME_PROBE", "true")
                buildConfigField("boolean", "HOME_EXPERIMENT", homeExperiment.toString())
                buildConfigField("boolean", "HOME_CLICK_TRACE", homeClickTrace.toString())
                buildConfigField("boolean", "HOME_RELOAD_UI", homeReloadUi.toString())
                buildConfigField("boolean", "HOME_MULTI", homeMulti.toString())
                buildConfigField("boolean", "ROOT_RELOAD", "true")
                buildConfigField("String", "ROOT_HELPER_SHA256", "\"FC4E5705574D48788FFF8B94B834D24A5235350AD1B87181B3EE979A94D6952A\"")
                resValue("string", "home_probe_description", if (homeExperiment) "桌面应用隐藏实验：默认关闭，手动重载，启用时仅可浏览，不可编辑" else "只读桌面诊断：仅在手动授权 Home 作用域后记录有限边界信息，不隐藏或修改图标")
                proguardFile("src/probe/keep.pro")
            }
        }
        create("lab") {
            initWith(getByName("debug"))
            applicationIdSuffix = ".lab"
            versionNameSuffix = "-lab"
            buildConfigField("boolean", "SETTINGS_ENTRY", "true")
        }
    }
    // Test catalog and test visibility declarations exist only in debug.
    listOf("beta", "release", "lab", "lsposed").forEach { sourceSets[it].java.srcDir("src/production/kotlin") }
    listOf("lab", "lsposed").forEach {
        sourceSets[it].java.srcDirs("src/bridge/kotlin", "../native/protocol")
    }
    sourceSets["lsposed"].java.srcDir("../native/host")
    if (homeProbe) {
        sourceSets["lsposed"].java.srcDir("src/probe/java")
        sourceSets["lsposed"].resources.setSrcDirs(listOf("src/probe/resources"))
        sourceSets["lsposed"].manifest.srcFile(if (homeExperiment) "src/probe/AndroidManifest-experiment.xml" else "src/probe/AndroidManifest.xml")
        sourceSets["lsposed"].jniLibs.srcDir("src/probe/jniLibs")
        packaging {
            jniLibs {
                useLegacyPackaging = true
                keepDebugSymbols.add("**/libbmw_scope_root.so")
            }
        }
        sourceSets["testDebug"].java.srcDir("src/probe/java")
        sourceSets["testDebug"].java.srcDir("src/probeTest/java")
    }
    sourceSets["testDebug"].java.srcDirs("../native/protocol", "../native/host", "src/lsposed/java")
    listOf("lsposed", "testDebug").forEach {
        sourceSets[it].java.srcDir(rootProject.layout.buildDirectory.dir("generated/settingsGuard"))
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    testOptions {
        unitTests.isIncludeAndroidResources = true
        unitTests.all {
            it.maxHeapSize = "2g"
            val cache = rootProject.file("../.buildenv/robolectric")
            it.doFirst { check(cache.isDirectory || cache.mkdirs()) }
            it.systemProperty("user.home", cache.absolutePath)
            it.systemProperty("maven.repo.local", cache.absolutePath)
            it.systemProperty("robolectric.dependency.repo.url", "https://repo.maven.apache.org/maven2")
        }
    }
}
tasks.matching { it.name == "preLsposedBuild" || it.name.startsWith("compileDebugUnitTest") }.configureEach {
    dependsOn(rootProject.tasks.named("prepareSettingsGuard"))
}
kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }
dependencies {
    val modernApi = files(rootProject.file("../.buildenv/native016/api-102.jar"))
    add("lsposedCompileOnly", modernApi)
    add("testDebugImplementation", modernApi)
    implementation(project(":contract"))
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.14.1")
}

// Public source builds intentionally do not ship compile-only SDK or generated native binary.
// Fail early with an actionable message instead of packaging a missing/unverified helper.
fun checkedSha(file: File, expected: String, preparation: String) {
    check(file.isFile) { preparation }
    val actual = MessageDigest.getInstance("SHA-256").digest(file.readBytes())
        .joinToString("") { "%02X".format(it) }
    check(actual == expected) { "Unexpected SHA-256: ${file.name}. $preparation" }
}
val verifyManagerHookApi by tasks.registering {
    val sdk = rootProject.file("../.buildenv/native016/api-102.jar")
    doLast { checkedSha(sdk, "A515DD7A53CD7A47C05E101DFF77D61ACB3091A97B20A885B9EA3494412DB985",
        "Run manager/Prepare-Native.ps1 (original compile-only libxposed API 102).") }
}
val verifyManagerRootHelper by tasks.registering {
    val helper = file("src/probe/jniLibs/armeabi-v7a/libbmw_scope_root.so")
    doLast {
        checkedSha(helper, "FC4E5705574D48788FFF8B94B834D24A5235350AD1B87181B3EE979A94D6952A",
            "Run manager/Build-RootHelper.ps1 with the pinned NDK r27d; do not relax the verifier.")
        check(helper.length() == 26448L) { "Unexpected original helper length." }
    }
}
tasks.matching { it.name == "preLsposedBuild" || it.name.startsWith("compileDebugUnitTest") }.configureEach {
    dependsOn(verifyManagerHookApi)
}
if (homeProbe) tasks.matching { it.name == "preLsposedBuild" }.configureEach {
    dependsOn(verifyManagerRootHelper)
}
