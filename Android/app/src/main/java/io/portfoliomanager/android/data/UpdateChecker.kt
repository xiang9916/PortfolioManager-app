package io.portfoliomanager.android.data

import android.content.Context
import android.content.SharedPreferences
import io.portfoliomanager.android.data.market.HttpTextFetcher
import io.portfoliomanager.android.data.market.UrlConnectionHttpFetcher

enum class UpdateSource(val rawValue: String) {
    GITHUB("github"),
    GITEE("gitee");

    companion object {
        fun fromRaw(raw: String?): UpdateSource? = values().firstOrNull { it.rawValue == raw }
    }
}

data class UpdateRelease(
    val tag: String,
    val source: UpdateSource,
    val releaseUrl: String,
    val name: String?,
)

sealed class UpdateCheckOutcome {
    data class UpToDate(val latestTag: String, val source: UpdateSource) : UpdateCheckOutcome()
    data class UpdateAvailable(val release: UpdateRelease) : UpdateCheckOutcome()
    data class Failed(val message: String) : UpdateCheckOutcome()
}

object VersionComparator {
    fun compare(lhs: String, rhs: String): Int {
        val left = parse(lhs)
        val right = parse(rhs)
        val core = compareCore(left.core, right.core)
        if (core != 0) return core
        return comparePrerelease(left.prerelease, right.prerelease)
    }

    private data class ParsedVersion(val core: List<String>, val prerelease: List<String>)

    private fun parse(raw: String): ParsedVersion {
        var text = raw.trim()
        while (text.startsWith("v") || text.startsWith("V")) text = text.substring(1)
        val plus = text.indexOf('+')
        if (plus >= 0) text = text.substring(0, plus)
        val hyphen = text.indexOf('-')
        val core = (if (hyphen >= 0) text.substring(0, hyphen) else text).split('.')
        val prerelease = if (hyphen >= 0) {
            text.substring(hyphen + 1).split('.', '-').filter { it.isNotEmpty() }
        } else {
            emptyList()
        }
        return ParsedVersion(core, prerelease)
    }

    private fun compareCore(lhs: List<String>, rhs: List<String>): Int {
        val count = maxOf(lhs.size, rhs.size)
        for (index in 0 until count) {
            val left = numericText(lhs.getOrNull(index) ?: "0")
            val right = numericText(rhs.getOrNull(index) ?: "0")
            val result = compareNumericText(left, right)
            if (result != 0) return result
        }
        return 0
    }

    private fun comparePrerelease(lhs: List<String>, rhs: List<String>): Int {
        if (lhs.isEmpty() && rhs.isEmpty()) return 0
        if (lhs.isEmpty()) return 1
        if (rhs.isEmpty()) return -1
        for ((left, right) in lhs.zip(rhs)) {
            val result = comparePrereleaseSegment(left, right)
            if (result != 0) return result
        }
        return compareValues(lhs.size, rhs.size)
    }

    private fun comparePrereleaseSegment(lhs: String, rhs: String): Int {
        val leftNumeric = isNumeric(lhs)
        val rightNumeric = isNumeric(rhs)
        if (leftNumeric && rightNumeric) return compareNumericText(lhs, rhs)
        if (leftNumeric != rightNumeric) return if (leftNumeric) 1 else -1
        return compareValues(lhs, rhs)
    }

    private fun isNumeric(segment: String): Boolean =
        segment.isNotEmpty() && segment.all { it in '0'..'9' }

    private fun numericText(segment: String): String {
        if (!isNumeric(segment)) return "0"
        return segment.trimStart('0').ifEmpty { "0" }
    }

    private fun compareNumericText(lhs: String, rhs: String): Int {
        val left = lhs.trimStart('0')
        val right = rhs.trimStart('0')
        if (left.length != right.length) return if (left.length < right.length) -1 else 1
        return compareValues(left, right)
    }

    private fun <T : Comparable<T>> compareValues(lhs: T, rhs: T): Int {
        if (lhs == rhs) return 0
        return if (lhs < rhs) -1 else 1
    }
}

class UpdateChecker(
    private val fetcher: HttpTextFetcher = UrlConnectionHttpFetcher(
        connectTimeoutMs = 5_000,
        readTimeoutMs = 8_000,
    ),
) {
    fun check(currentVersion: String): UpdateCheckOutcome {
        val failures = mutableListOf<String>()
        for (source in listOf(UpdateSource.GITHUB, UpdateSource.GITEE)) {
            try {
                val release = fetchBestRelease(source)
                return if (VersionComparator.compare(currentVersion, release.tag) < 0) {
                    UpdateCheckOutcome.UpdateAvailable(release)
                } else {
                    UpdateCheckOutcome.UpToDate(release.tag, release.source)
                }
            } catch (error: Exception) {
                failures += "${source.displayName}: ${error.message ?: error.javaClass.simpleName}"
            }
        }
        return UpdateCheckOutcome.Failed(failures.joinToString("; "))
    }

    private fun fetchBestRelease(source: UpdateSource): UpdateRelease {
        val response = fetcher.get(source.apiUrl, source.requestHeaders)
        if (response.statusCode !in 200..299) {
            throw IllegalStateException("HTTP ${response.statusCode}")
        }
        val rows = try {
            SimpleJson.parse(response.body) as? JsonArray
                ?: throw IllegalStateException("invalid release payload")
        } catch (error: IllegalArgumentException) {
            throw IllegalStateException("invalid release payload")
        }
        var best: UpdateRelease? = null
        for (item in rows.items) {
            val row = item as? JsonObject ?: continue
            if (row.bool("draft") == true) continue
            val tag = row.str("tag_name")?.takeIf { it.isNotEmpty() } ?: continue
            val release = UpdateRelease(
                tag = tag,
                source = source,
                releaseUrl = source.releasePageUrl(tag),
                name = row.str("name"),
            )
            val current = best
            if (current == null || VersionComparator.compare(release.tag, current.tag) > 0) {
                best = release
            }
        }
        return best ?: throw IllegalStateException("no published releases")
    }
}

private val UpdateSource.displayName: String
    get() = when (this) {
        UpdateSource.GITHUB -> "GitHub"
        UpdateSource.GITEE -> "Gitee"
    }

private val UpdateSource.apiUrl: String
    get() = when (this) {
        UpdateSource.GITHUB ->
            "https://api.github.com/repos/xiang9916/PortfolioManager-app/releases?per_page=10"
        UpdateSource.GITEE ->
            "https://gitee.com/api/v5/repos/xiang9916/PortfolioManager-app/releases?per_page=10"
    }

private val UpdateSource.requestHeaders: Map<String, String>
    get() = when (this) {
        UpdateSource.GITHUB -> mapOf(
            "Accept" to "application/vnd.github+json",
            "User-Agent" to "PortfolioManager",
        )
        UpdateSource.GITEE -> mapOf("User-Agent" to "PortfolioManager")
    }

private fun UpdateSource.releasePageUrl(tag: String): String = when (this) {
    UpdateSource.GITHUB -> "https://github.com/xiang9916/PortfolioManager-app/releases/tag/$tag"
    UpdateSource.GITEE -> "https://gitee.com/xiang9916/PortfolioManager-app/releases/tag/$tag"
}

class UpdateCache(context: Context) {
    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    val latestTag: String?
        get() = prefs.getString(KEY_LATEST_TAG, null)

    val latestSource: UpdateSource?
        get() = UpdateSource.fromRaw(prefs.getString(KEY_LATEST_SOURCE, null))

    fun save(release: UpdateRelease) {
        save(release.tag, release.source)
    }

    fun save(tag: String, source: UpdateSource) {
        prefs.edit()
            .putString(KEY_LATEST_TAG, tag)
            .putString(KEY_LATEST_SOURCE, source.rawValue)
            .apply()
    }

    fun clear() {
        prefs.edit()
            .remove(KEY_LATEST_TAG)
            .remove(KEY_LATEST_SOURCE)
            .apply()
    }

    companion object {
        const val PREFS_NAME = "pm_update_prefs"
        const val KEY_LATEST_TAG = "pm.update.latestTag"
        const val KEY_LATEST_SOURCE = "pm.update.latestSource"
    }
}
