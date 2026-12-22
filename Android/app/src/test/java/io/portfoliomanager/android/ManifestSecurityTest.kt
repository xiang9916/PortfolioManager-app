package io.portfoliomanager.android

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files
import java.nio.file.Paths

class ManifestSecurityTest {
    private fun manifest(): String {
        val candidates = listOf(
            Paths.get("src", "main", "AndroidManifest.xml"),
            Paths.get("app", "src", "main", "AndroidManifest.xml"),
            Paths.get("Android", "app", "src", "main", "AndroidManifest.xml"),
        )
        val path = candidates.firstOrNull { Files.isRegularFile(it) }
            ?: error("AndroidManifest.xml not found in expected relative locations")
        return String(Files.readAllBytes(path), Charsets.UTF_8)
    }

    @Test
    fun manifestDeclaresOnlyExpectedPermissions() {
        val text = manifest()
        val tags = Regex("""<uses-permission\b[^>]*>""", RegexOption.DOT_MATCHES_ALL)
            .findAll(text)
            .map { it.value.replace(Regex("""\s+"""), " ") }
            .toList()
        assertEquals("expected exactly four permissions", 4, tags.size)
        val names = tags.map {
            Regex("""android:name="([^"]+)"""").find(it)?.groupValues?.get(1)
                ?: error("uses-permission missing android:name: $it")
        }
        assertEquals(
            "expected INTERNET, CAMERA plus exactly two storage permissions",
            setOf(
                "android.permission.INTERNET",
                "android.permission.CAMERA",
                "android.permission.READ_EXTERNAL_STORAGE",
                "android.permission.MANAGE_EXTERNAL_STORAGE",
            ),
            names.toSet(),
        )
        val read = tags.single { it.contains("android.permission.READ_EXTERNAL_STORAGE") }
        assertTrue("READ_EXTERNAL_STORAGE must be capped at API 32", read.contains("android:maxSdkVersion=\"32\""))
        assertTrue(
            "MANAGE_EXTERNAL_STORAGE must be declared",
            tags.any { it.contains("android.permission.MANAGE_EXTERNAL_STORAGE") },
        )
        assertTrue("camera feature must be optional for LAN QR scanning", text.contains("android:required=\"false\""))
        assertTrue("LAN HTTP sync requires cleartext traffic", text.contains("android:usesCleartextTraffic=\"true\""))
    }

    @Test
    fun manifestNeverRequestsAdditionalSensitivePermissions() {
        val text = manifest()
        val forbidden = listOf(
            "android.permission.ACCESS_NETWORK_STATE",
            "android.permission.BIND_NOTIFICATION_LISTENER_SERVICE",
            "android.permission.BIND_ACCESSIBILITY_SERVICE",
        )
        for (permission in forbidden) {
            assertFalse("forbidden permission: $permission", text.contains(permission))
        }
    }

    @Test
    fun manifestRegistersLauncherActivity() {
        val text = manifest()
        assertTrue(text.contains(".MainActivity"))
        assertTrue(text.contains("android.intent.action.MAIN"))
        assertTrue(text.contains("android.intent.category.LAUNCHER"))
    }

    @Test
    fun manifestDisablesBackupAndUsesMipmapLauncherIcons() {
        val text = manifest()
        assertTrue(text.contains("android:allowBackup=\"false\""))
        assertTrue(text.contains("android:icon=\"@mipmap/ic_launcher\""))
        assertTrue(text.contains("android:roundIcon=\"@mipmap/ic_launcher_round\""))
    }

    @Test
    fun manifestRegistersShareAndViewImportFilters() {
        val text = manifest()
        assertTrue(text.contains("android:launchMode=\"singleTop\""))
        assertTrue(text.contains("android.intent.action.VIEW"))
        assertTrue(text.contains("android.intent.action.SEND"))
        assertTrue(text.contains("android.intent.category.DEFAULT"))
        assertTrue(text.contains("android.intent.category.BROWSABLE"))
        assertTrue(text.contains("android:scheme=\"content\""))
        assertTrue(text.contains("android:scheme=\"file\""))
        val mimeTypes = listOf(
            "application/json",
            "text/csv",
            "text/comma-separated-values",
            "text/plain",
            "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
            "application/vnd.ms-excel",
            "application/octet-stream",
            "*/*",
        )
        for (mime in mimeTypes) {
            assertTrue("missing mime type $mime", text.contains("android:mimeType=\"$mime\""))
        }
    }
}
