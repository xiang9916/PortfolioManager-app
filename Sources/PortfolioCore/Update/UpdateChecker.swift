import Foundation

public enum UpdateSource: String, Codable, Sendable {
    case github, gitee
}

public struct UpdateRelease: Equatable, Sendable {
    public let tag: String
    public let source: UpdateSource
    public let releaseURL: URL
    public let name: String?

    public init(tag: String, source: UpdateSource, releaseURL: URL, name: String?) {
        self.tag = tag
        self.source = source
        self.releaseURL = releaseURL
        self.name = name
    }
}

public enum UpdateCheckOutcome: Equatable, Sendable {
    case upToDate(latestTag: String, source: UpdateSource)
    case updateAvailable(UpdateRelease)
    case failed(String)
}

public enum VersionComparator {
    public static func compare(_ lhs: String, _ rhs: String) -> Int {
        let left = parse(lhs)
        let right = parse(rhs)
        let core = compareCore(left.core, right.core)
        if core != 0 { return core }
        return comparePrerelease(left.prerelease, right.prerelease)
    }

    private struct ParsedVersion {
        let core: [String]
        let prerelease: [String]
    }

    private static func parse(_ raw: String) -> ParsedVersion {
        var text = raw.trimmingCharacters(in: .whitespacesAndNewlines)
        while text.first == "v" || text.first == "V" { text.removeFirst() }
        if let plus = text.firstIndex(of: "+") { text = String(text[..<plus]) }
        let parts = text.split(separator: "-", maxSplits: 1, omittingEmptySubsequences: false)
        let core = parts.first.map {
            $0.split(separator: ".", omittingEmptySubsequences: false).map(String.init)
        } ?? []
        let prerelease = parts.count > 1
            ? parts[1].split(whereSeparator: { $0 == "." || $0 == "-" }).map(String.init)
            : []
        return ParsedVersion(core: core, prerelease: prerelease)
    }

    private static func compareCore(_ lhs: [String], _ rhs: [String]) -> Int {
        for index in 0..<max(lhs.count, rhs.count) {
            let left = index < lhs.count ? numericText(lhs[index]) : "0"
            let right = index < rhs.count ? numericText(rhs[index]) : "0"
            let result = compareNumericText(left, right)
            if result != 0 { return result }
        }
        return 0
    }

    private static func comparePrerelease(_ lhs: [String], _ rhs: [String]) -> Int {
        if lhs.isEmpty && rhs.isEmpty { return 0 }
        if lhs.isEmpty { return 1 }
        if rhs.isEmpty { return -1 }
        for (left, right) in zip(lhs, rhs) {
            let result = comparePrereleaseSegment(left, right)
            if result != 0 { return result }
        }
        return compareValues(lhs.count, rhs.count)
    }

    private static func comparePrereleaseSegment(_ lhs: String, _ rhs: String) -> Int {
        let leftNumeric = isNumeric(lhs)
        let rightNumeric = isNumeric(rhs)
        if leftNumeric && rightNumeric { return compareNumericText(lhs, rhs) }
        if leftNumeric != rightNumeric { return leftNumeric ? 1 : -1 }
        return compareValues(lhs, rhs)
    }

    private static func isNumeric(_ segment: String) -> Bool {
        !segment.isEmpty && segment.allSatisfy { $0.isASCII && $0.isNumber }
    }

    private static func numericText(_ segment: String) -> String {
        guard isNumeric(segment) else { return "0" }
        let trimmed = segment.drop(while: { $0 == "0" })
        return trimmed.isEmpty ? "0" : String(trimmed)
    }

    private static func compareNumericText(_ lhs: String, _ rhs: String) -> Int {
        let left = lhs.drop(while: { $0 == "0" })
        let right = rhs.drop(while: { $0 == "0" })
        if left.count != right.count { return left.count < right.count ? -1 : 1 }
        return compareValues(String(left), String(right))
    }

    private static func compareValues<T: Comparable>(_ lhs: T, _ rhs: T) -> Int {
        if lhs == rhs { return 0 }
        return lhs < rhs ? -1 : 1
    }
}

public struct UpdateChecker: Sendable {
    public typealias Fetcher = @Sendable (URL, [String: String]) async throws -> (Data, Int)

    private enum Failure: LocalizedError {
        case http(Int)
        case invalidPayload
        case noReleases

        var errorDescription: String? {
            switch self {
            case .http(let status): return "HTTP \(status)"
            case .invalidPayload: return "invalid release payload"
            case .noReleases: return "no published releases"
            }
        }
    }

    private struct ReleaseRow: Decodable {
        let tagName: String?
        let name: String?
        let draft: Bool?

        enum CodingKeys: String, CodingKey {
            case tagName = "tag_name"
            case name
            case draft
        }
    }

    private let fetcher: Fetcher

    public init() {
        self.fetcher = Self.fetchWithURLSession
    }

    public init(fetcher: @escaping Fetcher) {
        self.fetcher = fetcher
    }

    public func check(currentVersion: String) async -> UpdateCheckOutcome {
        var failures: [String] = []
        for source in [UpdateSource.github, .gitee] {
            do {
                let release = try await fetchBestRelease(from: source)
                if VersionComparator.compare(currentVersion, release.tag) < 0 {
                    return .updateAvailable(release)
                }
                return .upToDate(latestTag: release.tag, source: release.source)
            } catch {
                failures.append("\(source.displayName): \(error.localizedDescription)")
            }
        }
        return .failed(failures.joined(separator: "; "))
    }

    private func fetchBestRelease(from source: UpdateSource) async throws -> UpdateRelease {
        let (data, status) = try await fetcher(source.apiURL, source.requestHeaders)
        guard (200..<300).contains(status) else { throw Failure.http(status) }
        let rows: [ReleaseRow]
        do {
            rows = try JSONDecoder().decode([ReleaseRow].self, from: data)
        } catch {
            throw Failure.invalidPayload
        }
        var best: UpdateRelease?
        for row in rows where row.draft != true {
            guard let tag = row.tagName, !tag.isEmpty,
                  let releaseURL = source.releasePageURL(tag: tag) else { continue }
            let release = UpdateRelease(tag: tag, source: source, releaseURL: releaseURL, name: row.name)
            if let current = best, VersionComparator.compare(release.tag, current.tag) <= 0 { continue }
            best = release
        }
        guard let best else { throw Failure.noReleases }
        return best
    }

    private static func fetchWithURLSession(_ url: URL, _ headers: [String: String]) async throws -> (Data, Int) {
        let configuration = URLSessionConfiguration.ephemeral
        configuration.timeoutIntervalForRequest = 8
        configuration.timeoutIntervalForResource = 8
        let session = URLSession(configuration: configuration)
        defer { session.finishTasksAndInvalidate() }
        var request = URLRequest(url: url)
        request.httpMethod = "GET"
        request.timeoutInterval = 8
        for (name, value) in headers {
            request.setValue(value, forHTTPHeaderField: name)
        }
        let (data, response) = try await session.data(for: request)
        let status = (response as? HTTPURLResponse)?.statusCode ?? 0
        return (data, status)
    }
}

private extension UpdateSource {
    var displayName: String {
        switch self {
        case .github: return "GitHub"
        case .gitee: return "Gitee"
        }
    }

    var apiURL: URL {
        switch self {
        case .github:
            return URL(string: "https://api.github.com/repos/xiang9916/PortfolioManager-app/releases?per_page=10")!
        case .gitee:
            return URL(string: "https://gitee.com/api/v5/repos/xiang9916/PortfolioManager-app/releases?per_page=10")!
        }
    }

    var requestHeaders: [String: String] {
        switch self {
        case .github:
            return ["Accept": "application/vnd.github+json", "User-Agent": "PortfolioManager"]
        case .gitee:
            return ["User-Agent": "PortfolioManager"]
        }
    }

    func releasePageURL(tag: String) -> URL? {
        let base: String
        switch self {
        case .github: base = "https://github.com/xiang9916/PortfolioManager-app/releases/tag/"
        case .gitee: base = "https://gitee.com/xiang9916/PortfolioManager-app/releases/tag/"
        }
        return URL(string: base + tag)
    }
}

public final class UpdateCheckCache {
    public static let latestTagKey = "pm.update.latestTag"
    public static let latestSourceKey = "pm.update.latestSource"

    private let defaults: UserDefaults

    public init(defaults: UserDefaults = .standard) {
        self.defaults = defaults
    }

    public var latestTag: String? {
        defaults.string(forKey: Self.latestTagKey)
    }

    public var latestSource: UpdateSource? {
        guard let raw = defaults.string(forKey: Self.latestSourceKey) else { return nil }
        return UpdateSource(rawValue: raw)
    }

    public func save(_ release: UpdateRelease) {
        save(tag: release.tag, source: release.source)
    }

    public func save(tag: String, source: UpdateSource) {
        defaults.set(tag, forKey: Self.latestTagKey)
        defaults.set(source.rawValue, forKey: Self.latestSourceKey)
    }

    public func clear() {
        defaults.removeObject(forKey: Self.latestTagKey)
        defaults.removeObject(forKey: Self.latestSourceKey)
    }
}
