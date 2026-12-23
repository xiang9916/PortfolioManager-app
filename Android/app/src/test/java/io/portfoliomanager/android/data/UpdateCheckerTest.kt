package io.portfoliomanager.android.data

import android.content.Context
import io.portfoliomanager.android.data.market.HttpResponse
import io.portfoliomanager.android.data.market.HttpTextFetcher
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class UpdateCheckerTest {
    private val githubApi =
        "https://api.github.com/repos/xiang9916/PortfolioManager-app/releases?per_page=10"
    private val giteeApi =
        "https://gitee.com/api/v5/repos/xiang9916/PortfolioManager-app/releases?per_page=10"

    private val context get() = RuntimeEnvironment.getApplication()

    private data class SeenRequest(val url: String, val headers: Map<String, String>)

    @Before
    fun clearCacheBefore() {
        prefs().edit().clear().commit()
    }

    @After
    fun clearCacheAfter() {
        prefs().edit().clear().commit()
    }

    private fun prefs() = context.getSharedPreferences(UpdateCache.PREFS_NAME, Context.MODE_PRIVATE)

    private fun quote(value: String): String =
        "\"" + value.replace("\\", "\\\\").replace("\"", "\\\"") + "\""

    private fun release(
        tag: String,
        name: String? = null,
        draft: Boolean = false,
        prerelease: Boolean = false,
    ): String {
        val fields = mutableListOf(
            "\"tag_name\":${quote(tag)}",
            "\"draft\":$draft",
            "\"prerelease\":$prerelease",
        )
        if (name != null) fields += "\"name\":${quote(name)}"
        return "{${fields.joinToString(",")}}"
    }

    private fun releasesJSON(vararg rows: String): String = "[${rows.joinToString(",")}]"

    private fun checker(
        requests: MutableList<SeenRequest> = mutableListOf(),
        handler: (String, Map<String, String>) -> HttpResponse,
    ): UpdateChecker = UpdateChecker(
        HttpTextFetcher { url, headers ->
            requests += SeenRequest(url, headers)
            handler(url, headers)
        },
    )

    // MARK: - VersionComparator

    @Test
    fun versionComparatorOrdersPrereleaseBeforeStable() {
        val ordered = listOf(
            "0.8-alpha.5",
            "0.8-alpha.6",
            "0.8-beta.1",
            "0.8-rc.1",
            "0.8-rc.2",
            "0.8",
            "0.8.1",
            "1.0",
        )
        for (index in 0 until ordered.lastIndex) {
            val lower = ordered[index]
            val higher = ordered[index + 1]
            assertTrue("$lower should be older than $higher", VersionComparator.compare(lower, higher) < 0)
            assertTrue("$higher should be newer than $lower", VersionComparator.compare(higher, lower) > 0)
        }
        for (version in ordered) {
            assertEquals(0, VersionComparator.compare(version, version))
        }
    }

    @Test
    fun versionComparatorHandlesLeadingVAndMissingSegments() {
        assertEquals(0, VersionComparator.compare("v0.8", "0.8.0"))
        assertEquals(0, VersionComparator.compare("V1.0", "v1.0.0"))
        assertEquals(0, VersionComparator.compare("v0.8-alpha.5", "0.8.0-alpha.5"))
        assertTrue(VersionComparator.compare("0.8", "0.8.1") < 0)
        assertTrue(VersionComparator.compare("0.9.9", "1.0") < 0)
        assertTrue(VersionComparator.compare("v1.0", "0.9.9") > 0)
        assertTrue(VersionComparator.compare("1.0.1", "1.0") > 0)
    }

    @Test
    fun versionComparatorOrdersNumericAndAlphabeticPrereleaseSegments() {
        assertTrue(VersionComparator.compare("1.0-1", "1.0-alpha") > 0)
        assertTrue(VersionComparator.compare("1.0-build.10", "1.0-build.2") > 0)
        assertTrue(VersionComparator.compare("1.0-rc", "1.0-rc.1") < 0)
        assertTrue(VersionComparator.compare("1.0-rc.1", "1.0.0") < 0)
        assertTrue(VersionComparator.compare("0.8-beta.2", "0.8-rc.1") < 0)
    }

    @Test
    fun versionComparatorComparesLargeNumericIdentifiersNumerically() {
        assertTrue(
            VersionComparator.compare("1.0-build.100000000000000000000", "1.0-build.2") > 0,
        )
        assertEquals(0, VersionComparator.compare("1.0-build.010", "1.0-build.10"))
        assertTrue(VersionComparator.compare("1.0.100000000000000000000", "1.0.9") > 0)
    }

    // MARK: - UpdateChecker

    @Test
    fun gitHubSuccessUsesHighestReleaseAndSendsHeaders() {
        val body = releasesJSON(
            release(tag = "v0.8.0", name = "旧版"),
            release(tag = "v0.8.1", name = "稳定版"),
            release(tag = "v0.7.9", name = "更旧"),
        )
        val requests = mutableListOf<SeenRequest>()
        val checker = checker(requests) { url, _ ->
            assertEquals("api.github.com", java.net.URI(url).host)
            HttpResponse(200, body)
        }

        val outcome = checker.check("0.8-alpha.5")

        val available = outcome as? UpdateCheckOutcome.UpdateAvailable
            ?: error("expected updateAvailable, got $outcome")
        val release = available.release
        assertEquals("v0.8.1", release.tag)
        assertEquals(UpdateSource.GITHUB, release.source)
        assertEquals(
            "https://github.com/xiang9916/PortfolioManager-app/releases/tag/v0.8.1",
            release.releaseUrl,
        )
        assertEquals("稳定版", release.name)
        assertEquals(1, requests.size)
        assertEquals(githubApi, requests.single().url)
        assertEquals("application/vnd.github+json", requests.single().headers["Accept"])
        assertEquals("PortfolioManager", requests.single().headers["User-Agent"])
        assertNull(requests.single().headers["Authorization"])
    }

    @Test
    fun gitHubFailureFallsBackToGitee() {
        val giteeBody = releasesJSON(release(tag = "v0.9.0", name = "Gitee 新版"))
        val requests = mutableListOf<SeenRequest>()
        val checker = checker(requests) { url, _ ->
            if (url == githubApi) HttpResponse(503, "unavailable")
            else HttpResponse(200, giteeBody)
        }

        val outcome = checker.check("0.8.0")

        val available = outcome as? UpdateCheckOutcome.UpdateAvailable
            ?: error("expected gitee fallback, got $outcome")
        val release = available.release
        assertEquals("v0.9.0", release.tag)
        assertEquals(UpdateSource.GITEE, release.source)
        assertEquals(
            "https://gitee.com/xiang9916/PortfolioManager-app/releases/tag/v0.9.0",
            release.releaseUrl,
        )
        assertEquals("Gitee 新版", release.name)
        assertEquals(listOf(githubApi, giteeApi), requests.map { it.url })
        assertEquals(mapOf("User-Agent" to "PortfolioManager"), requests.last().headers)
    }

    @Test
    fun gitHubMalformedJSONFallsBackToGitee() {
        val giteeBody = releasesJSON(release(tag = "v0.8.2"))
        val checker = checker { url, _ ->
            if (url == githubApi) HttpResponse(200, "not-json")
            else HttpResponse(200, giteeBody)
        }

        val outcome = checker.check("0.8.1")

        val available = outcome as? UpdateCheckOutcome.UpdateAvailable
            ?: error("expected gitee fallback, got $outcome")
        assertEquals("v0.8.2", available.release.tag)
        assertEquals(UpdateSource.GITEE, available.release.source)
        assertNull(available.release.name)
    }

    @Test
    fun skipsDraftsButIncludesPrereleases() {
        val body = releasesJSON(
            release(tag = "v9.0.0", name = "草稿", draft = true),
            release(tag = "v0.9.0-beta.1", name = "Beta", prerelease = true),
            release(tag = "v0.9.0-alpha.9", name = "Alpha", prerelease = true),
            release(tag = "v0.8.1", name = "旧稳定版"),
        )
        val checker = checker { url, _ ->
            assertEquals(githubApi, url)
            HttpResponse(200, body)
        }

        val outcome = checker.check("0.8.1")

        val available = outcome as? UpdateCheckOutcome.UpdateAvailable
            ?: error("expected prerelease update, got $outcome")
        assertEquals("v0.9.0-beta.1", available.release.tag)
        assertEquals(UpdateSource.GITHUB, available.release.source)
        assertEquals("Beta", available.release.name)
    }

    @Test
    fun gitHubWithOnlyDraftsFallsBackToGitee() {
        val githubBody = releasesJSON(
            release(tag = "v9.0.0", draft = true),
            release(tag = "v0.9.0-rc.1", draft = true, prerelease = true),
        )
        val giteeBody = releasesJSON(release(tag = "v0.8.5", name = "Gitee 稳定版"))
        val requests = mutableListOf<SeenRequest>()
        val checker = checker(requests) { url, _ ->
            if (url == githubApi) HttpResponse(200, githubBody) else HttpResponse(200, giteeBody)
        }

        val outcome = checker.check("0.8.1")

        val available = outcome as? UpdateCheckOutcome.UpdateAvailable
            ?: error("expected gitee fallback, got $outcome")
        assertEquals("v0.8.5", available.release.tag)
        assertEquals(UpdateSource.GITEE, available.release.source)
        assertEquals(listOf(githubApi, giteeApi), requests.map { it.url })
    }

    @Test
    fun bothSourcesFailingReturnsFailed() {
        val requests = mutableListOf<SeenRequest>()
        val checker = checker(requests) { url, _ ->
            if (url == githubApi) throw RuntimeException("offline")
            HttpResponse(200, "[]")
        }

        val outcome = checker.check("0.8.0")

        val failed = outcome as? UpdateCheckOutcome.Failed
            ?: error("expected failed, got $outcome")
        assertFalse(failed.message.isEmpty())
        assertEquals(listOf(githubApi, giteeApi), requests.map { it.url })
    }

    @Test
    fun nonOkGiteeAfterGitHubFailureReturnsFailed() {
        val checker = checker { _, _ -> HttpResponse(502, "error") }

        val outcome = checker.check("0.8.0")

        val failed = outcome as? UpdateCheckOutcome.Failed
            ?: error("expected failed, got $outcome")
        assertTrue(failed.message.contains("502"))
    }

    @Test
    fun upToDateWhenCurrentVersionIsNotOlder() {
        val body = releasesJSON(release(tag = "v0.8.0"))
        val checker = checker { url, _ ->
            assertEquals(githubApi, url)
            HttpResponse(200, body)
        }

        assertEquals(
            UpdateCheckOutcome.UpToDate("v0.8.0", UpdateSource.GITHUB),
            checker.check("0.8.0"),
        )
        assertEquals(
            UpdateCheckOutcome.UpToDate("v0.8.0", UpdateSource.GITHUB),
            checker.check("0.9.0"),
        )
    }

    // MARK: - UpdateCache

    @Test
    fun cacheSavesReadsAndClears() {
        val cache = UpdateCache(context)
        assertNull(cache.latestTag)
        assertNull(cache.latestSource)

        cache.save(
            UpdateRelease(
                tag = "v0.9.0",
                source = UpdateSource.GITEE,
                releaseUrl = "https://gitee.com/xiang9916/PortfolioManager-app/releases/tag/v0.9.0",
                name = "新版",
            ),
        )
        assertEquals("v0.9.0", cache.latestTag)
        assertEquals(UpdateSource.GITEE, cache.latestSource)
        assertEquals("v0.9.0", prefs().getString("pm.update.latestTag", null))
        assertEquals("gitee", prefs().getString("pm.update.latestSource", null))

        prefs().edit().putString("pm.update.latestSource", "unknown").commit()
        assertNull(cache.latestSource)

        cache.save("v1.0.0", UpdateSource.GITHUB)
        assertEquals("v1.0.0", cache.latestTag)
        assertEquals(UpdateSource.GITHUB, cache.latestSource)
        assertEquals(UpdateSource.GITHUB, UpdateCache(context).latestSource)

        cache.clear()
        assertNull(cache.latestTag)
        assertNull(cache.latestSource)
    }
}
