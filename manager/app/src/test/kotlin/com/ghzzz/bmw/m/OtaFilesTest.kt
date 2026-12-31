package com.ghzzz.bmw.m

import com.ghzzz.bmw.m.ota.OtaFormat
import com.ghzzz.bmw.m.ota.OtaDownloadRules
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35])
class OtaFilesTest {
    private val spec=OtaFormat.official("https://miwear.cdn.orig.bigota.d.miui.com/OS4.0.202.0.VOFAECNXM/grasslte-ota_full-OS4.0.202.0.VOFAECNXM-user-15.0-d77f46bab5.zip")
    @Test fun privateResumeRecordAndScopedCleanupOnly(){
        val app=RuntimeEnvironment.getApplication()
        OtaFiles.folder(app).mkdirs()
        val paths=OtaFiles.paths(app,spec)
        assertEquals(OtaFiles.folder(app).canonicalFile,paths.target.parentFile)
        val resume=OtaDownloadRules.Resume(1000,"ETag","\"test\"")
        OtaFiles.writeRecord(paths.record,spec,resume)
        val stored=OtaFiles.readRecord(paths.record)
        assertEquals(spec.uri().toString(),stored?.url)
        assertEquals(resume,stored?.resume)
        paths.partial.writeBytes(byteArrayOf(1,2))
        val outside=File(app.filesDir,spec.file()).apply{writeText("outside")}
        assertFalse(OtaFiles.deleteCompleted(app,outside));assertTrue(outside.isFile)
        assertTrue(OtaFiles.discard(app,spec))
        assertFalse(paths.partial.exists());assertFalse(paths.record.exists());assertTrue(outside.isFile)
        paths.target.writeText("test")
        assertFalse(OtaFiles.discard(app,spec));assertTrue(paths.target.isFile)
        assertTrue(OtaFiles.deleteCompleted(app,paths.target));assertFalse(paths.target.exists())
        assertTrue(outside.isFile)
    }
}