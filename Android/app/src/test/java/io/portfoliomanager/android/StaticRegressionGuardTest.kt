package io.portfoliomanager.android

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths

/** 源码级防回归守卫：覆盖 JVM 单测无法直接触达的 SQLite 写入与 Compose 修饰符参数。 */
class StaticRegressionGuardTest {
    private fun sourceRoot(): Path = listOf(
        Paths.get("src", "main", "java"),
        Paths.get("app", "src", "main", "java"),
        Paths.get("Android", "app", "src", "main", "java"),
    ).firstOrNull { Files.isDirectory(it) }
        ?: error("Android main source root not found in expected relative locations")

    private fun read(relativePath: String): String =
        String(Files.readAllBytes(sourceRoot().resolve(relativePath)), Charsets.UTF_8)

    private fun functionBody(source: String, marker: String): String {
        val markerStart = source.indexOf(marker)
        require(markerStart >= 0) { "marker not found: $marker" }
        val open = source.indexOf('{', markerStart)
        require(open >= 0) { "function body not found: $marker" }
        var depth = 0
        for (index in open until source.length) {
            when (source[index]) {
                '{' -> depth++
                '}' -> {
                    depth--
                    if (depth == 0) return source.substring(open + 1, index)
                }
            }
        }
        error("unbalanced braces for $marker")
    }

    @Test
    fun writeSyncMetaDoesNotShadowContentValuesPut() {
        val body = functionBody(
            read("io/portfoliomanager/android/data/LedgerRepository.kt"),
            "private fun writeSyncMeta(",
        )
        assertFalse("local fun put shadows ContentValues.put", Regex("""(?m)^\s*fun\s+put\s*\(""").containsMatchIn(body))
        assertTrue("helper must be named writeEntry", body.contains("fun writeEntry(key: String, value: String)"))
        assertTrue("must call ContentValues.put explicitly on this", body.contains("this.put(\"key\", key)"))
        assertTrue("must call ContentValues.put explicitly on this", body.contains("this.put(\"value\", value)"))
    }

    @Test
    fun noLocalFunctionNamedPutInFilesUsingContentValues() {
        val offenders = Files.walk(sourceRoot()).use { paths ->
            paths.filter { Files.isRegularFile(it) && it.toString().endsWith(".kt") }
                .filter { path ->
                    val text = String(Files.readAllBytes(path), Charsets.UTF_8)
                    text.contains("ContentValues") && Regex("""(?m)^[ \t]+fun\s+put\s*\(""").containsMatchIn(text)
                }
                .map { it.toString() }
                .toList()
        }
        assertTrue("local fun put must not exist alongside ContentValues: $offenders", offenders.isEmpty())
    }

    @Test
    fun sectionCardDisablesHardwareShadowAndUsesOneDpHairline() {
        val source = read("io/portfoliomanager/android/ui/UiComponents.kt")
        val body = functionBody(source, "fun SectionCard(")
        assertTrue("SectionCard shadows must be disabled", body.contains("shadowElevation = 0.dp"))
        assertFalse("SectionCard must not branch shadow on theme", body.contains("shadowElevation = if"))
        assertTrue("light border must be 1.dp theme.hairline", body.contains("BorderStroke(1.dp, theme.hairline)"))
        assertTrue("dark border must be 1.dp hairline at 0.78 alpha", body.contains("BorderStroke(1.dp, theme.hairline.copy(alpha = 0.78f))"))
    }

    @Test
    fun transactionListCardDisablesHardwareShadowAndUsesOneDpHairline() {
        val source = read("io/portfoliomanager/android/ui/DetailsScreen.kt")
        val body = functionBody(source, "private fun TransactionDetailCard(")
        assertTrue("TransactionDetailCard shadows must be disabled", body.contains("shadowElevation = 0.dp"))
        assertFalse("TransactionDetailCard must not use 2.dp shadow", body.contains("shadowElevation = 2.dp"))
        assertTrue("light border must be 1.dp theme.hairline", body.contains("BorderStroke(1.dp, theme.hairline)"))
        assertTrue("dark border must be 1.dp hairline at 0.78 alpha", body.contains("BorderStroke(1.dp, theme.hairline.copy(alpha = 0.78f))"))
    }
}
