plugins {
    id("com.android.application") version "8.7.2" apply false
    kotlin("android") version "2.1.21" apply false
    kotlin("jvm") version "2.1.21" apply false
}

// Compile the pinned standalone compatibility guard, without the Quick Launch app or UI.
tasks.register<Sync>("prepareSettingsGuard") {
    from(file("native/compat")) {
        include("com/ghzzz/bmw/ql/nativeprefs/AttachGuard.java")
    }
    into(layout.buildDirectory.dir("generated/settingsGuard"))
}
