import XCTest
@testable import PortfolioCore

private final class SyncTestBox<T>: @unchecked Sendable {
    private let lock = NSLock()
    private var value: T
    init(_ value: T) { self.value = value }
    func get() -> T { lock.lock(); defer { lock.unlock() }; return value }
    func set(_ newValue: T) { lock.lock(); value = newValue; lock.unlock() }
}

/// 局域网同步 HTTP 服务（ADR 0015）：本地 loopback GET/POST 往返与鉴权。
final class LanSyncServerTests: XCTestCase {
    private var tmpDir: URL!

    override func setUpWithError() throws {
        tmpDir = FileManager.default.temporaryDirectory
            .appendingPathComponent("pm-lan-tests-" + UUID().uuidString)
        try FileManager.default.createDirectory(at: tmpDir, withIntermediateDirectories: true)
    }

    override func tearDownWithError() throws {
        try? FileManager.default.removeItem(at: tmpDir)
    }

    private func makeDB(_ name: String) throws -> Database {
        try Database(path: tmpDir.appendingPathComponent(name).path)
    }

    private func makePayload() throws -> Data {
        let db = try makeDB("payload-" + UUID().uuidString + ".db")
        try db.upsertStrategyGroup(StrategyGroup(id: "growth", name: "成长策略"))
        try db.upsertAssets([
            Asset(key: "DEMO-A", name: "虚构标的 A", pool: .domestic,
                  currency: "CNY", strategyGroupId: "growth")
        ])
        try db.upsertHoldings([Holding(assetKey: "DEMO-A", quantity: 10,
                                       costBasis: 50, currency: "CNY",
                                       asOfDate: "2026-03-31")])
        try db.upsertQuotes([Quote(symbol: "DEMO-A", price: 10, currency: "CNY",
                                   date: "2026-03-31", source: "fixture")])
        return try BackupManager(db: db, backupDir: tmpDir).exportAssetOnlyJSON()
    }

    private func send(_ request: URLRequest) -> (status: Int, data: Data) {
        let semaphore = DispatchSemaphore(value: 0)
        let box = SyncTestBox<(Int, Data)>((0, Data()))
        let task = URLSession.shared.dataTask(with: request) { data, response, _ in
            let status = (response as? HTTPURLResponse)?.statusCode ?? -1
            box.set((status, data ?? Data()))
            semaphore.signal()
        }
        task.resume()
        if semaphore.wait(timeout: .now() + 10) == .timedOut {
            task.cancel()
            return (-1, Data())
        }
        return box.get()
    }

    private func request(url: String, method: String = "GET",
                         token: String? = nil, body: Data? = nil) -> URLRequest {
        var req = URLRequest(url: URL(string: url)!)
        req.httpMethod = method
        req.timeoutInterval = 10
        if let token { req.setValue(token, forHTTPHeaderField: "X-Sync-Token") }
        if let body {
            req.httpBody = body
            req.setValue("application/json", forHTTPHeaderField: "Content-Type")
        }
        return req
    }

    private func qrObject(_ info: LanSyncSessionInfo) throws -> [String: Any] {
        let data = Data(info.qrPayloadJSON.utf8)
        return try XCTUnwrap(try JSONSerialization.jsonObject(with: data) as? [String: Any])
    }

    func testMacToAndroidGetRoundtripAndTokenValidation() throws {
        let payload = try makePayload()
        let server = LanSyncServer()
        let info = try server.start(
            direction: .macToAndroid,
            payloadProvider: { payload },
            onReceivePayload: { _ in })
        defer { server.stop() }

        XCTAssertNotNil(info.token.range(of: "^[0-9a-f]{32}$", options: .regularExpression))
        XCTAssertEqual(info.direction, .macToAndroid)
        XCTAssertFalse(info.localIP.isEmpty)
        XCTAssertGreaterThan(info.port, 0)
        XCTAssertEqual(info.url, "http://\(info.localIP):\(info.port)")
        XCTAssertEqual(info.assetsURL, info.url + "/api/v1/assets")

        let qr = try qrObject(info)
        XCTAssertEqual((qr["v"] as? NSNumber)?.intValue, 1)
        XCTAssertEqual(qr["dir"] as? String, "mac_to_android")
        XCTAssertEqual(qr["host"] as? String, info.localIP)
        XCTAssertEqual((qr["port"] as? NSNumber)?.intValue, Int(info.port))
        XCTAssertEqual(qr["token"] as? String, info.token)
        XCTAssertFalse((qr["device"] as? String ?? "").isEmpty)

        let endpoint = "http://127.0.0.1:\(info.port)/api/v1/assets"
        let ok = send(request(url: endpoint, token: info.token))
        XCTAssertEqual(ok.status, 200)
        let root = try XCTUnwrap(try JSONSerialization.jsonObject(with: ok.data) as? [String: Any])
        XCTAssertEqual((root["schema_version"] as? NSNumber)?.intValue, 12)
        XCTAssertEqual((root["assets"] as? [[String: Any]])?.count, 1)
        XCTAssertEqual((root["strategy_groups"] as? [[String: Any]])?.count, 2)

        // token 错误 → 401
        let badToken = send(request(url: endpoint, token: "feedfacefeedfacefeedfacefeedface"))
        XCTAssertEqual(badToken.status, 401)
        let missingToken = send(request(url: endpoint))
        XCTAssertEqual(missingToken.status, 401)
        // 方向不匹配（端口是 mac_to_android，却发 POST）→ 403
        let wrongDirection = send(request(url: endpoint, method: "POST",
                                          token: info.token, body: payload))
        XCTAssertEqual(wrongDirection.status, 403)
        // 未知路径 → 404
        let notFound = send(request(url: "http://127.0.0.1:\(info.port)/nope",
                                     token: info.token))
        XCTAssertEqual(notFound.status, 404)
    }

    func testAndroidToMacPostCallbackAndValidation() throws {
        let payload = try makePayload()
        let received = SyncTestBox<Data?>(nil)
        let server = LanSyncServer()
        let info = try server.start(
            direction: .androidToMac,
            payloadProvider: { Data() },
            onReceivePayload: { data in received.set(data) })
        defer { server.stop() }

        let qr = try qrObject(info)
        XCTAssertEqual(qr["dir"] as? String, "android_to_mac")
        let endpoint = "http://127.0.0.1:\(info.port)/api/v1/assets"

        // 方向不匹配（android_to_mac 端口发 GET）→ 403
        let wrongDirection = send(request(url: endpoint, token: info.token))
        XCTAssertEqual(wrongDirection.status, 403)
        // token 错误 → 401，且不触发接收回调
        let badToken = send(request(url: endpoint, method: "POST",
                                    token: "00000000000000000000000000000000",
                                    body: payload))
        XCTAssertEqual(badToken.status, 401)
        XCTAssertNil(received.get())
        // 合法 token 但非法 payload → 400，且不触发接收回调
        let invalid = send(request(url: endpoint, method: "POST",
                                   token: info.token, body: Data("not-json".utf8)))
        XCTAssertEqual(invalid.status, 400)
        XCTAssertNil(received.get())
        // 合法 token + 合法 payload → 200 pending_confirmation，回调收到原样 body
        let ok = send(request(url: endpoint, method: "POST",
                              token: info.token, body: payload))
        XCTAssertEqual(ok.status, 200)
        let root = try XCTUnwrap(try JSONSerialization.jsonObject(with: ok.data) as? [String: Any])
        XCTAssertEqual(root["ok"] as? Bool, true)
        XCTAssertEqual(root["status"] as? String, "pending_confirmation")
        XCTAssertEqual(received.get(), payload)
    }

    func testStopIsIdempotentAndAllowsRestart() throws {
        let payload = try makePayload()
        let server = LanSyncServer()
        let first = try server.start(direction: .macToAndroid,
                                     payloadProvider: { payload },
                                     onReceivePayload: { _ in })
        server.stop()
        server.stop()
        let second = try server.start(direction: .macToAndroid,
                                      payloadProvider: { payload },
                                      onReceivePayload: { _ in })
        defer { server.stop() }
        XCTAssertNotEqual(first.token, second.token)
        XCTAssertGreaterThan(second.port, 0)
        let ok = send(request(url: "http://127.0.0.1:\(second.port)/api/v1/assets",
                              token: second.token))
        XCTAssertEqual(ok.status, 200)
    }
}
