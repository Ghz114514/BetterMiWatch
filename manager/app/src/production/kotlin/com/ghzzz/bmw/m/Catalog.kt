package com.ghzzz.bmw.m

import com.ghzzz.bmw.contract.ModuleRegistry
import com.ghzzz.bmw.contract.QuickLaunch
import com.ghzzz.bmw.contract.WristBack

internal val catalog = ModuleRegistry(BuildConfig.APPLICATION_ID, listOf(QuickLaunch.spec, WristBack.spec))
