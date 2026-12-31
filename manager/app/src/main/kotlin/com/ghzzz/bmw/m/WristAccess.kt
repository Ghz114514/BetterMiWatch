package com.ghzzz.bmw.m

import android.accessibilityservice.AccessibilityServiceInfo
import android.content.Context
import android.view.accessibility.AccessibilityManager
import com.ghzzz.bmw.contract.WristBack

/** A one-shot, user-requested observation. Never infer service connection or gesture success. */
internal enum class WristAccess(val label: String) {
    LISTED("系统列为已启用"),
    NOT_LISTED("启用列表未见腕返"),
    UNKNOWN("无法读取启用列表")
}

internal fun readWristAccess(context: Context) = wristAccessFrom {
    val manager = context.getSystemService(AccessibilityManager::class.java)
    manager.getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_ALL_MASK)
        .asSequence().map { it.resolveInfo?.serviceInfo?.packageName }
}

internal fun wristAccessFrom(enabledPackages: () -> Sequence<String?>): WristAccess = try {
    var incomplete = false
    val found = enabledPackages().any {
        if (it.isNullOrBlank()) incomplete = true
        it == WristBack.PACKAGE
    }
    when {
        found -> WristAccess.LISTED
        incomplete -> WristAccess.UNKNOWN
        else -> WristAccess.NOT_LISTED
    }
} catch (_: RuntimeException) {
    WristAccess.UNKNOWN
}
