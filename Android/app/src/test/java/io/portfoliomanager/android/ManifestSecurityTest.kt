package io.portfoliomanager.android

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
    fun manifestDeclaresZeroUsesPermissionElements() {
        val text = manifest()
        assertFalse("uses-permission is forbidden", Regex("""<uses-permission\b""").containsMatchIn(text))
        assertFalse(
            "uses-permission-sdk-* is forbidden",
            Regex("""<uses-permission-sdk-\d+\b""").containsMatchIn(text),
        )
        assertFalse("android.permission declarations are forbidden", text.contains("android.permission."))
    }

    @Test
    fun manifestNeverRequestsNetworkOrSensitivePermissions() {
        val text = manifest()
        val forbidden = listOf(
            "android.permission.INTERNET",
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
}
