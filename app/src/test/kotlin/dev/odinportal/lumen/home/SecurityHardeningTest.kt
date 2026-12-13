package dev.odinportal.lumen.home

import android.app.Application
import android.content.pm.ApplicationInfo
import androidx.test.core.app.ApplicationProvider
import dev.odinportal.lumen.home.update.MAX_RELEASE_JSON_BYTES
import dev.odinportal.lumen.home.update.apkFileName
import dev.odinportal.lumen.home.update.readReleaseJson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.xmlpull.v1.XmlPullParser
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException

/** Regressions for the 1.0.0 security audit: backups, cleartext, and bounded reads of files and downloads. */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class SecurityHardeningTest {
    private val context: Application = ApplicationProvider.getApplicationContext()

    @Test
    fun `nothing goes to cloud backup and cleartext traffic is off`() {
        val flags = context.applicationInfo.flags
        assertEquals(0, flags and ApplicationInfo.FLAG_ALLOW_BACKUP)
        assertEquals(0, flags and ApplicationInfo.FLAG_USES_CLEARTEXT_TRAFFIC)
    }

    @Test
    fun `the extraction rules keep everything out of the cloud and the keys out of a device transfer`() {
        val parser = context.resources.getXml(R.xml.data_extraction_rules)
        val excluded = mutableMapOf<String, MutableList<String>>()
        var section: String? = null
        while (parser.next() != XmlPullParser.END_DOCUMENT) {
            if (parser.eventType != XmlPullParser.START_TAG) continue
            when (parser.name) {
                "cloud-backup", "device-transfer" -> section = parser.name
                "include" -> fail("nothing is included explicitly: ${parser.getAttributeValue(null, "path")}")
                "exclude" -> excluded.getOrPut(section!!) { mutableListOf() } +=
                    "${parser.getAttributeValue(null, "domain")}:${parser.getAttributeValue(null, "path")}"
            }
        }
        val cloud = excluded["cloud-backup"].orEmpty()
        listOf("root", "file", "database", "sharedpref", "external", "device_root", "device_file", "device_database", "device_sharedpref")
            .forEach { assertTrue("cloud backup keeps $it", "$it:." in cloud) }
        assertTrue(excluded["device-transfer"].orEmpty().contains("file:datastore/credentials.preferences_pb"))
    }

    @Test
    fun `a backup file is read only up to its cap`() {
        val text = """{"lumenBackup":1}"""
        assertEquals(text, ActivityBackupFiles.readCapped(ByteArrayInputStream(text.toByteArray())))
        val exact = ByteArray(ActivityBackupFiles.MAX_BYTES) { 'a'.code.toByte() }
        assertEquals(ActivityBackupFiles.MAX_BYTES, ActivityBackupFiles.readCapped(ByteArrayInputStream(exact))!!.length)
        var served = 0L
        val endless = object : java.io.InputStream() {
            override fun read(): Int = 'a'.code.also { served++ }
            override fun read(b: ByteArray, off: Int, len: Int): Int {
                b.fill('a'.code.toByte(), off, off + len)
                served += len
                return len
            }
        }
        assertNull(ActivityBackupFiles.readCapped(endless))
        assertTrue("read $served bytes", served <= ActivityBackupFiles.MAX_BYTES + 64 * 1024)
    }

    @Test
    fun `a release tag never names a path`() {
        assertEquals("Lumen-1.0.0.apk", apkFileName("1.0.0"))
        assertEquals("Lumen-1.1.0-rc1.apk", apkFileName("1.1.0-rc1"))
        val hostile = apkFileName("../../files/datastore/x")
        assertFalse(hostile.contains('/'))
        assertFalse(hostile.contains('\\'))
        assertEquals("Lumen-update.apk", apkFileName("///"))
    }

    @Test
    fun `GitHub's answer is size capped`() {
        assertEquals("{}", readReleaseJson(ByteArrayInputStream("{}".toByteArray())))
        try {
            readReleaseJson(ByteArrayInputStream(ByteArray(MAX_RELEASE_JSON_BYTES + 1)))
            fail("an oversized answer was read")
        } catch (_: IOException) {
        }
    }

}
