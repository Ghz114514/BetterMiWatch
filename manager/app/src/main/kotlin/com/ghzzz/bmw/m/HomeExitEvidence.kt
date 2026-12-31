package com.ghzzz.bmw.m

import android.os.Binder
import android.os.Bundle
import android.os.IBinder
import java.util.concurrent.atomic.AtomicBoolean

/** Validate only after the existing authenticated ordered Home response was accepted. */
internal object HomeExitEvidence {
    data class Witness(val pid:Int,val token:IBinder)
    fun validPid(reported:Int,previous:Int,manager:Int):Boolean=
        reported>1&&reported!=manager&&(previous==0||reported==previous)
    fun parse(bundle:Bundle?,previous:Int,manager:Int):Witness?{
        try{
            if(bundle==null||bundle.keySet()!=setOf(ScopeReloadProtocol.HOME_EXIT_PID,ScopeReloadProtocol.HOME_EXIT_TOKEN))return null
            val pid=bundle.getInt(ScopeReloadProtocol.HOME_EXIT_PID,0)
            val token=bundle.getBinder(ScopeReloadProtocol.HOME_EXIT_TOKEN)?:return null
            // Never accept an object local to the manager process.
            if(!validPid(pid,previous,manager)||token is Binder)return null
            return Witness(pid,token)
        }catch(_:Exception){return null}
    }
}
/** A death report, timeout or explicit cancellation can finish only once; timeout is never proof. */
internal class ExitOnce {
    private val done=AtomicBoolean(false)
    fun finish():Boolean=done.compareAndSet(false,true)
}