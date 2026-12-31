package com.ghzzz.bmw.m

import com.ghzzz.bmw.contract.Entry
import com.ghzzz.bmw.contract.ModuleRegistry
import com.ghzzz.bmw.contract.ModuleSpec
import com.ghzzz.bmw.contract.QuickLaunch
import com.ghzzz.bmw.contract.WristBack

internal val catalog = ModuleRegistry(BuildConfig.APPLICATION_ID, listOf(
    QuickLaunch.spec,
    WristBack.spec,
    ModuleSpec("fixture", "测试应用", "com.ghzzz.bmw.fixture",
        if (BuildConfig.FIXTURE_SETTINGS) Entry.PublicSettings("com.ghzzz.bmw.fixture.Settings")
        else Entry.Launcher)
))
