package dev.herdr.android

import android.content.pm.PackageManager
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/**
 * Headless Android 15 PackageManager archive parser gate:
 * Verifies any built APK passed via `-Dhc.verify.apk=<path>` (or the local release/debug APK
 * if present) parses into a non-null [android.content.pm.PackageInfo] with expected
 * package name, activities, services, receivers, and providers — catching `packageinfo is null`
 * regressions before release.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ApkPackageVerifyTest {

    @Test
    fun builtApkParsesCleanlyIntoNonNullPackageInfo() {
        val explicitPath = System.getProperty("hc.verify.apk")?.takeIf { it.isNotBlank() }
        val candidates = listOfNotNull(
            explicitPath?.let(::File),
            File("build/outputs/apk/release/app-release.apk"),
            File("build/outputs/apk/release/app-release-unsigned.apk"),
            File("build/outputs/apk/debug/app-debug.apk"),
        )
        val apk = candidates.firstOrNull { it.exists() && it.length() > 1024L }
        assumeTrue("No built APK found yet to parse-verify", apk != null)

        val ctx = ApplicationProvider.getApplicationContext<android.content.Context>()
        val flags = PackageManager.GET_ACTIVITIES or
            PackageManager.GET_SERVICES or
            PackageManager.GET_RECEIVERS or
            PackageManager.GET_PROVIDERS or
            PackageManager.GET_PERMISSIONS or
            PackageManager.GET_META_DATA

        val info = ctx.packageManager.getPackageArchiveInfo(apk!!.absolutePath, flags)
        assertNotNull("PackageManager.getPackageArchiveInfo returned null for ${apk.absolutePath}", info)
        assertEquals("dev.herdr.android", info!!.packageName)
        assertTrue("Expected MainActivity + aliases in parsed PackageInfo", (info.activities?.size ?: 0) >= 6)
        assertTrue(
            "MainActivity must be declared in PackageInfo",
            info.activities?.any { it.name == "dev.herdr.android.MainActivity" } == true,
        )
        assertTrue("Expected DictationForegroundService", (info.services?.size ?: 0) >= 1)
        assertTrue("Expected receivers", (info.receivers?.size ?: 0) >= 2)
        assertTrue("Expected providers", (info.providers?.size ?: 0) >= 1)
    }
}
