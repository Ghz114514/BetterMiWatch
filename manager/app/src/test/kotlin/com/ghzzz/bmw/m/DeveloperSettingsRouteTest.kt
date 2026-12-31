package com.ghzzz.bmw.m
import android.content.pm.ActivityInfo
import android.content.pm.ApplicationInfo
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35])
class DeveloperSettingsRouteTest {
    private fun route()=ActivityInfo().apply{
        packageName=DeveloperSettingsRoute.TARGET.packageName
        name=DeveloperSettingsRoute.TARGET.className
        exported=true;enabled=true
        applicationInfo=ApplicationInfo().apply{uid=1000;enabled=true}
    }
    @Test fun exactUnprotectedSystemActivityOnly(){
        assertTrue(DeveloperSettingsRoute.routeMatches(route(),1000))
        assertFalse(DeveloperSettingsRoute.routeMatches(route(),10042))
        assertFalse(DeveloperSettingsRoute.routeMatches(route().apply{exported=false},1000))
        assertFalse(DeveloperSettingsRoute.routeMatches(route().apply{permission="android.permission.WRITE_SECURE_SETTINGS"},1000))
        assertFalse(DeveloperSettingsRoute.routeMatches(route().apply{name="com.example.Imposter"},1000))
        assertNull(DeveloperSettingsRoute.resolve(RuntimeEnvironment.getApplication().packageManager))
    }
}