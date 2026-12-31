plugins {
    id("com.android.application") version "8.7.2" apply false
    kotlin("android") version "2.1.21" apply false
    kotlin("jvm") version "2.1.21" apply false
}

// Compile exactly the accepted guard from Quick Launch, without its app, UI, or data store.
tasks.register<Sync>("prepareSettingsGuard") {
    from(file("../quicklaunch/native/host")) {
        include("com/ghzzz/bmw/ql/nativeprefs/AttachGuard.java")
    }
    into(layout.buildDirectory.dir("generated/settingsGuard"))
}
