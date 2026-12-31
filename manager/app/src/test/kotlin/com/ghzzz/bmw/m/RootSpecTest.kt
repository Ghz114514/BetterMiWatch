package com.ghzzz.bmw.m

import org.junit.Assert.*
import org.junit.Test

class RootSpecTest {
    private val good="/data/app/~~a+b==/com.ghzzz.bmw.m-abc==/lib/arm/libbmw_scope_root.so"
    @Test fun commandAcceptsOnlySignedPackageNativeLocationAndFixedEnum() {
        assertEquals("'"+good+"' settings",RootSpec.fixedCommand(good,ReloadTarget.SETTINGS))
        assertEquals("'"+good+"' home",RootSpec.fixedCommand(good,ReloadTarget.HOME))
        assertNull(RootSpec.fixedCommand("/data/local/tmp/libbmw_scope_root.so",ReloadTarget.HOME))
        assertNull(RootSpec.fixedCommand(good+";id",ReloadTarget.HOME))
        assertNull(RootSpec.fixedCommand(good.replace("lib/arm","lib/arm64"),ReloadTarget.HOME))
        assertNull(RootSpec.fixedCommand(good.replace("com.ghzzz.bmw.m","com.other"),ReloadTarget.HOME))
    }
    @Test fun replyMustHaveExactUidAndFixedScope() {
        assertEquals(1000,RootSpec.readyUid("BMW_READY:1000",ReloadTarget.SETTINGS))
        assertEquals(10032,RootSpec.readyUid("BMW_READY:10032",ReloadTarget.HOME))
        assertNull(RootSpec.readyUid("BMW_READY:1000",ReloadTarget.HOME))
        assertNull(RootSpec.readyUid("BMW_READY:10032",ReloadTarget.SETTINGS))
        assertNull(RootSpec.readyUid("BMW_READY:10032;other",ReloadTarget.HOME))
        assertNull(RootSpec.readyUid("BMW_READY:100032",ReloadTarget.HOME))
    }
    @Test fun noSuccessBeforeCommitAndSignalNotSameAsExit() {
        assertEquals("协议异常 · 未授权发送",RootSpec.result("BMW_RESULT:SENT_EXITED_NEW",false))
        assertEquals("已发送 · 尚未证实旧进程退出",RootSpec.result("BMW_RESULT:SENT_NOT_YET_EXITED",true))
        assertEquals("旧进程确认退出 · 新进程待确认",RootSpec.result("BMW_RESULT:SENT_EXITED",true))
        assertEquals("旧进程退出 · 新主进程已出现",RootSpec.result("BMW_RESULT:SENT_EXITED_NEW",true))
        assertEquals("系统暂不支持安全pidfd · 已拒绝",RootSpec.result("BMW_RESULT:DENIED_PIDFD",true))
        assertEquals("响应缺失 · 结果未知",RootSpec.result(null,true))
    }
}