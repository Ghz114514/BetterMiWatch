package com.ghzzz.bmw.m
import kotlin.math.roundToInt

/** Fractional rotary accumulation; one gentle tick per effective movement no faster than 80 ms. */
internal class CrownMotion {
    private var residual=0f
    private var lastTick:Long?=null
    fun distance(axis:Float,density:Float):Int{
        if(!axis.isFinite()||!density.isFinite()||density<=0f)return 0
        residual-=axis.coerceIn(-8f,8f)*42f*density
        val pixels=residual.roundToInt()
        residual-=pixels
        return pixels
    }
    fun tick(before:Int,after:Int,now:Long):Boolean{
        if(before==after){residual=0f;return false}
        val last=lastTick
        if(last!=null&&now-last<80L)return false
        lastTick=now
        return true
    }
}