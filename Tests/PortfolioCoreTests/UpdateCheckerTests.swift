import XCTest
@testable import PortfolioCore

private struct StubError: Error {}

private actor RequestLog {
    private var entries: [(url: URL, headers: [String: String])] = []

    func record(url: URL, headers: [String: String]) {
        entries.append((url: url, headers: headers))
    }

    func all() -> [(url: URL, headers: [String: String])] { entries }
}

final class UpdateCheckerTests: XCTestCase {
    private let githubAPI = "https://api.github.com/repos/xiang9916/PortfolioManager-app/releases?per_page=10"
    private let giteeAPI = "https://gitee.com/api/v5/repos/xiang9916/PortfolioManager-app/releases?per_page=10"

    private func releasesJSON(_ releases: [[String: Any]]) -> Data {
        try! JSONSerialization.data(withJSONObject: releases)
    }

    private func release(
        tag: String,
        name: String? = nil,
        draft: Bool = false,
        prerelease: Bool = false
    ) -> [String: Any] {
        var row: [String: Any] = ["tag_name": tag, "draft": draft, "prerelease": prerelease]
        if let name { row["name"] = name }
        return row
    }

    // MARK: - VersionComparator

    func testVersionComparatorOrdersPrereleaseBeforeStable() {
        let ordered = [
            "0.8-alpha.5",
            "0.8-alpha.6",
            "0.8-beta.1",
            "0.8-rc.1",
            "0.8-rc.2",
            "0.8",
            "0.8.1",
            "1.0",
        ]
        for index in ordered.indices.dropLast() {
            let lower = ordered[index]
            let higher = ordered[index + 1]
            XCTAssertLessThan(VersionComparator.compare(lower, higher), 0, "\(lower) should be older than \(higher)")
            XCTAssertGreaterThan(VersionComparator.compare(higher, lower), 0, "\(higher) should be newer than \(lower)")
        }
        for version in ordered {
            XCTAssertEqual(VersionComparator.compare(version, version), 0)
        }
    }

    func testVersionComparatorHandlesLeadingVAndMissingSegments() {
        XCTAssertEqual(VersionComparator.compare("v0.8", "0.8.0"), 0)
        XCTAssertEqual(VersionComparator.compare("V1.0", "v1.0.0"), 0)
        XCTAssertEqual(VersionComparator.compare("v0.8-alpha.5", "0.8.0-alpha.5"), 0)
        XCTAssertLessThan(VersionComparator.compare("0.8", "0.8.1"), 0)
        XCTAssertLessThan(VersionComparator.compare("0.9.9", "1.0"), 0)
        XCTAssertGreaterThan(VersionComparator.compare("v1.0", "0.9.9"), 0)
        XCTAssertGreaterThan(VersionComparator.compare("1.0.1", "1.0"), 0)
    }

    func testVersionComparatorOrdersNumericAndAlphabeticPrereleaseSegments() {
        XCTAssertGreaterThan(VersionComparator.compare("1.0-1", "1.0-alpha"), 0)
        XCTAssertGreaterThan(VersionComparator.compare("1.0-build.10", "1.0-build.2"), 0)
        XCTAssertLessThan(VersionComparator.compare("1.0-rc", "1.0-rc.1"), 0)
        XCTAssertLessThan(VersionComparator.compare("1.0-rc.1", "1.0.0"), 0)
        XCTAssertLessThan(VersionComparator.compare("0.8-beta.2", "0.8-rc.1"), 0)
    }

    func testVersionComparatorComparesLargeNumericIdentifiersNumerically() {
        XCTAssertGreaterThan(
            VersionComparator.compare("1.0-build.100000000000000000000", "1.0-build.2"), 0)
        XCTAssertEqual(VersionComparator.compare("1.0-build.010", "1.0-build.10"), 0)
        XCTAssertGreaterThan(VersionComparator.compare("1.0.100000000000000000000", "1.0.9"), 0)
    }

    // MARK: - UpdateChecker

    func testGitHubSuccessUsesHighestReleaseAndSendsHeaders() async throws {
        let body = releasesJSON([
            release(tag: "v0.8.0", name: "旧版"),
            release(tag: "v0.8.1", name: "稳定版"),
            release(tag: "v0.7.9", name: "更旧"),
        ])
        let log = RequestLog()
        let checker = UpdateChecker { url, headers in
            await log.record(url: url, headers: headers)
            guard url.host == "api.github.com" else { throw StubError() }
            return (body, 200)
        }

        let outcome = await checker.check(currentVersion: "0.8-alpha.5")

        guard case .updateAvailable(let release) = outcome else {
            return XCTFail("expected updateAvailable, got \(outcome)")
        }
        XCTAssertEqual(release.tag, "v0.8.1")
        XCTAssertEqual(release.source, .github)
        XCTAssertEqual(
            release.releaseURL.absoluteString,
            "https://github.com/xiang9916/PortfolioManager-app/releases/tag/v0.8.1"
        )
        XCTAssertEqual(release.name, "稳定版")
        let requests = await log.all()
        XCTAssertEqual(requests.count, 1)
        XCTAssertEqual(requests.first?.url.absoluteString, githubAPI)
        XCTAssertEqual(requests.first?.headers["Accept"], "application/vnd.github+json")
        XCTAssertEqual(requests.first?.headers["User-Agent"], "PortfolioManager")
        XCTAssertNil(requests.first?.headers["Authorization"])
    }

    func testGitHubFailureFallsBackToGitee() async {
        let giteeBody = releasesJSON([release(tag: "v0.9.0", name: "Gitee 新版")])
        let log = RequestLog()
        let checker = UpdateChecker { url, headers in
            await log.record(url: url, headers: headers)
            if url.host == "api.github.com" { return (Data("unavailable".utf8), 503) }
            return (giteeBody, 200)
        }

        let outcome = await checker.check(currentVersion: "0.8.0")

        guard case .updateAvailable(let release) = outcome else {
            return XCTFail("expected gitee fallback, got \(outcome)")
        }
        XCTAssertEqual(release.tag, "v0.9.0")
        XCTAssertEqual(release.source, .gitee)
        XCTAssertEqual(
            release.releaseURL.absoluteString,
            "https://gitee.com/xiang9916/PortfolioManager-app/releases/tag/v0.9.0"
        )
        XCTAssertEqual(release.name, "Gitee 新版")
        let requests = await log.all()
        XCTAssertEqual(requests.map(\.url.absoluteString), [githubAPI, giteeAPI])
        XCTAssertEqual(requests.last?.headers, ["User-Agent": "PortfolioManager"])
    }

    func testGitHubMalformedJSONFallsBackToGitee() async {
        let giteeBody = releasesJSON([release(tag: "v0.8.2")])
        let checker = UpdateChecker { url, _ in
            if url.host == "api.github.com" { return (Data("not-json".utf8), 200) }
            return (giteeBody, 200)
        }

        let outcome = await checker.check(currentVersion: "0.8.1")

        guard case .updateAvailable(let release) = outcome else {
            return XCTFail("expected gitee fallback, got \(outcome)")
        }
        XCTAssertEqual(release.tag, "v0.8.2")
        XCTAssertEqual(release.source, .gitee)
        XCTAssertNil(release.name)
    }

    func testSkipsDraftsButIncludesPrereleases() async {
        let body = releasesJSON([
            release(tag: "v9.0.0", name: "草稿", draft: true),
            release(tag: "v0.9.0-beta.1", name: "Beta", prerelease: true),
            release(tag: "v0.9.0-alpha.9", name: "Alpha", prerelease: true),
            release(tag: "v0.8.1", name: "旧稳定版"),
        ])
        let checker = UpdateChecker { url, _ in
            guard url.host == "api.github.com" else { throw StubError() }
            return (body, 200)
        }

        let outcome = await checker.check(currentVersion: "0.8.1")

        guard case .updateAvailable(let release) = outcome else {
            return XCTFail("expected prerelease update, got \(outcome)")
        }
        XCTAssertEqual(release.tag, "v0.9.0-beta.1")
        XCTAssertEqual(release.source, .github)
        XCTAssertEqual(release.name, "Beta")
    }

    func testGitHubWithOnlyDraftsFallsBackToGitee() async {
        let githubBody = releasesJSON([
            release(tag: "v9.0.0", draft: true),
            release(tag: "v0.9.0-rc.1", draft: true, prerelease: true),
        ])
        let giteeBody = releasesJSON([release(tag: "v0.8.5", name: "Gitee 稳定版")])
        let log = RequestLog()
        let checker = UpdateChecker { url, headers in
            await log.record(url: url, headers: headers)
            if url.host == "api.github.com" { return (githubBody, 200) }
            return (giteeBody, 200)
        }

        let outcome = await checker.check(currentVersion: "0.8.1")

        guard case .updateAvailable(let release) = outcome else {
            return XCTFail("expected gitee fallback, got \(outcome)")
        }
        XCTAssertEqual(release.tag, "v0.8.5")
        XCTAssertEqual(release.source, .gitee)
        let requests = await log.all()
        XCTAssertEqual(requests.map(\.url.absoluteString), [githubAPI, giteeAPI])
    }

    func testBothSourcesFailingReturnsFailed() async {
        let log = RequestLog()
        let checker = UpdateChecker { url, headers in
            await log.record(url: url, headers: headers)
            if url.host == "api.github.com" { throw StubError() }
            return (Data("[]".utf8), 200)
        }

        let outcome = await checker.check(currentVersion: "0.8.0")

        guard case .failed(let message) = outcome else {
            return XCTFail("expected failed, got \(outcome)")
        }
        XCTAssertFalse(message.isEmpty)
        let requests = await log.all()
        XCTAssertEqual(requests.map(\.url.absoluteString), [githubAPI, giteeAPI])
    }

    func testNonOKGiteeAfterGitHubFailureReturnsFailed() async {
        let checker = UpdateChecker { _, _ in (Data("error".utf8), 502) }

        let outcome = await checker.check(currentVersion: "0.8.0")

        guard case .failed(let message) = outcome else {
            return XCTFail("expected failed, got \(outcome)")
        }
        XCTAssertTrue(message.contains("502"))
    }

    func testUpToDateWhenCurrentVersionIsNotOlder() async {
        let body = releasesJSON([release(tag: "v0.8.0")])
        let checker = UpdateChecker { url, _ in
            guard url.host == "api.github.com" else { throw StubError() }
            return (body, 200)
        }

        let same = await checker.check(currentVersion: "0.8.0")
        XCTAssertEqual(same, .upToDate(latestTag: "v0.8.0", source: .github))
        let newer = await checker.check(currentVersion: "0.9.0")
        XCTAssertEqual(newer, .upToDate(latestTag: "v0.8.0", source: .github))
    }

    // MARK: - UpdateCheckCache

    func testCacheSavesReadsAndClears() throws {
        let suite = "UpdateCheckerTests.\(UUID().uuidString)"
        let defaults = try XCTUnwrap(UserDefaults(suiteName: suite))
        defer { defaults.removePersistentDomain(forName: suite) }
        let cache = UpdateCheckCache(defaults: defaults)

        XCTAssertNil(cache.latestTag)
        XCTAssertNil(cache.latestSource)

        let url = try XCTUnwrap(URL(string: "https://gitee.com/xiang9916/PortfolioManager-app/releases/tag/v0.9.0"))
        cache.save(UpdateRelease(tag: "v0.9.0", source: .gitee, releaseURL: url, name: "新版"))
        XCTAssertEqual(cache.latestTag, "v0.9.0")
        XCTAssertEqual(cache.latestSource, .gitee)
        XCTAssertEqual(defaults.string(forKey: "pm.update.latestTag"), "v0.9.0")
        XCTAssertEqual(defaults.string(forKey: "pm.update.latestSource"), "gitee")

        defaults.set("unknown", forKey: "pm.update.latestSource")
        XCTAssertNil(cache.latestSource)

        cache.save(tag: "v1.0.0", source: .github)
        XCTAssertEqual(cache.latestTag, "v1.0.0")
        XCTAssertEqual(cache.latestSource, .github)

        cache.clear()
        XCTAssertNil(cache.latestTag)
        XCTAssertNil(cache.latestSource)
    }
}
