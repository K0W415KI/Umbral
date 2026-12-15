package com.jfedele.wol

import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class UpdatesTest {
    private fun release(tag: String, assets: String, extra: String = "") = """
        {"tag_name":"$tag","draft":false,"prerelease":false,"body":"Notas",$extra
         "assets":[$assets]}
    """.trimIndent()

    private val apk = """{"name":"WOL-Android-1.2.apk","size":123,
        "browser_download_url":"https://github.com/K0W415KI/WOL-Android/releases/download/v1.2/WOL-Android-1.2.apk"}"""

    @Test fun parsesLatestRelease() {
        val r = Updates.parseRelease(release("v1.2", """{"name":"notas.txt","browser_download_url":"https://x/notas.txt"},$apk"""))!!
        assertEquals("1.2", r.version)
        assertEquals(123L, r.size)
        assertTrue(r.apkUrl.endsWith("WOL-Android-1.2.apk"))
        assertEquals("Notas", r.notes)
    }

    @Test fun ignoresReleasesWithoutApkOrNotFinal() {
        assertNull(Updates.parseRelease(release("v1.2", "")))
        assertNull(Updates.parseRelease(release("v1.2", apk).replace("\"prerelease\":false", "\"prerelease\":true")))
        assertNull(Updates.parseRelease(release("", apk)))
        assertNull(Updates.parseRelease(release("v1.2", apk.replace("https://", "http://"))))
    }

    @Test fun comparesVersions() {
        assertTrue(Updates.isNewer("1.2", "1.1"))
        assertTrue(Updates.isNewer("1.10", "1.9"))
        assertTrue(Updates.isNewer("2.0", "1.9.9"))
        assertTrue(Updates.isNewer("v1.1.1", "1.1"))
        assertFalse(Updates.isNewer("1.1", "1.1"))
        assertFalse(Updates.isNewer("1.1.0", "1.1"))
        assertFalse(Updates.isNewer("1.0", "1.1"))
    }

    @Test fun sinApiUsaLaRedireccionDeLaPaginaWeb() {
        val r = Updates.releaseFromWeb("https://github.com/K0W415KI/Umbral/releases/tag/v2.2.2")!!
        assertEquals("2.2.2", r.version)
        assertEquals("https://github.com/K0W415KI/Umbral/releases/download/v2.2.2/Umbral-2.2.2.apk", r.apkUrl)
        assertEquals(0L, r.size)                                                   // se toma el de la descarga
        assertEquals("1.10", Updates.versionFromLocation("/K0W415KI/Umbral/releases/tag/v1.10?x=1"))
        assertNull(Updates.versionFromLocation("https://github.com/K0W415KI/Umbral/releases"))   // sin releases
        assertNull(Updates.versionFromLocation("https://github.com/K0W415KI/Umbral/releases/tag/beta"))
        assertNull(Updates.versionFromLocation(null))
    }
}