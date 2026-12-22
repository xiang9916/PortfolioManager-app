import Foundation
import Network
import Darwin

/// 局域网资产同步方向（ADR 0015）。
public enum LanSyncDirection: String, Codable, Hashable, Sendable {
    /// Mac 提供数据，Android 拉取。
    case macToAndroid = "mac_to_android"
    /// Android 推送数据到 Mac，Mac 端先预览确认再覆盖。
    case androidToMac = "android_to_mac"
}

/// 一次局域网同步会话信息；`qrPayloadJSON` 是展示给 Android 扫描的固定 JSON。
public struct LanSyncSessionInfo: Codable, Hashable, Sendable {
    public let url: String
    public let token: String
    public let direction: LanSyncDirection
    public let qrPayloadJSON: String
    public let localIP: String
    public let port: UInt16

    public init(url: String, token: String, direction: LanSyncDirection,
                qrPayloadJSON: String, localIP: String, port: UInt16) {
        self.url = url; self.token = token; self.direction = direction
        self.qrPayloadJSON = qrPayloadJSON; self.localIP = localIP; self.port = port
    }

    public var assetsURL: String { url + "/api/v1/assets" }
}

public enum LanSyncServerError: Error, LocalizedError, Sendable {
    case listenerFailed(String)
    case startTimeout

    public var errorDescription: String? {
        switch self {
        case .listenerFailed(let message): return "LAN sync listener failed: " + message
        case .startTimeout: return "LAN sync listener start timed out"
        }
    }
}

private final class LanSyncStartState: @unchecked Sendable {
    let semaphore = DispatchSemaphore(value: 0)
    private let lock = NSLock()
    private var resolved = false
    private var port: UInt16?
    private var failure: Error?

    func resolve(port: UInt16?, error: Error?) {
        lock.lock()
        defer { lock.unlock() }
        if resolved { return }
        resolved = true
        self.port = port
        self.failure = error
        semaphore.signal()
    }

    func result() -> (port: UInt16?, error: Error?) {
        lock.lock()
        defer { lock.unlock() }
        return (port, failure)
    }
}

private struct LanSyncHTTPResponse {
    let status: Int
    let reason: String
    let body: Data
    let contentType: String

    func serialized() -> Data {
        var head = "HTTP/1.1 \(status) \(reason)\r\n"
        head += "Content-Type: \(contentType)\r\n"
        head += "Content-Length: \(body.count)\r\n"
        head += "Connection: close\r\n\r\n"
        var data = Data(head.utf8)
        data.append(body)
        return data
    }

    static func json(status: Int, reason: String, object: [String: Any]) -> LanSyncHTTPResponse {
        let data = (try? JSONSerialization.data(withJSONObject: object)) ?? Data("{}".utf8)
        return LanSyncHTTPResponse(status: status, reason: reason, body: data,
                                   contentType: "application/json")
    }
}

/// 纯 Swift / Network.framework 的轻量局域网同步 HTTP 服务。
public final class LanSyncServer: @unchecked Sendable {
    private let queue = DispatchQueue(label: "com.portfoliomanager.lansync")
    private let queueKey = DispatchSpecificKey<UInt8>()
    private var listener: NWListener?
    private var connections: [ObjectIdentifier: NWConnection] = [:]
    private var activeDirection: LanSyncDirection?
    private var activeToken: String?
    private var payloadProvider: (() throws -> Data)?
    private var onReceivePayload: ((Data) -> Void)?
    private var onReceivePreview: ((AssetSyncPreview, Data) -> Void)?

    public init() {
        queue.setSpecific(key: queueKey, value: 1)
    }

    deinit {
        listener?.cancel()
    }

    @discardableResult
    public func start(direction: LanSyncDirection,
                      payloadProvider: @escaping () throws -> Data,
                      onReceivePayload: @escaping (Data) -> Void) throws -> LanSyncSessionInfo {
        try startInternal(direction: direction, payloadProvider: payloadProvider,
                          onReceivePayload: onReceivePayload, onReceivePreview: nil)
    }

    @discardableResult
    public func start(direction: LanSyncDirection,
                      payloadProvider: @escaping () throws -> Data,
                      onReceivePayload: @escaping (AssetSyncPreview, Data) -> Void) throws -> LanSyncSessionInfo {
        try startInternal(direction: direction, payloadProvider: payloadProvider,
                          onReceivePayload: nil, onReceivePreview: onReceivePayload)
    }

    private func startInternal(direction: LanSyncDirection,
                               payloadProvider: @escaping () throws -> Data,
                               onReceivePayload: ((Data) -> Void)?,
                               onReceivePreview: ((AssetSyncPreview, Data) -> Void)?) throws -> LanSyncSessionInfo {
        stop()
        let token = Self.randomToken()
        let localIP = Self.localIPv4()
        let parameters = NWParameters.tcp
        parameters.allowLocalEndpointReuse = true
        let listener: NWListener
        do {
            listener = try NWListener(using: parameters)
        } catch {
            throw LanSyncServerError.listenerFailed(error.localizedDescription)
        }

        let state = LanSyncStartState()
        listener.stateUpdateHandler = { newState in
            switch newState {
            case .ready:
                if let rawPort = listener.port?.rawValue, let port = UInt16(exactly: rawPort) {
                    state.resolve(port: port, error: nil)
                } else {
                    state.resolve(port: nil,
                                  error: LanSyncServerError.listenerFailed("no bound port"))
                }
            case .failed(let error):
                state.resolve(port: nil, error: error)
            case .cancelled:
                state.resolve(port: nil,
                              error: LanSyncServerError.listenerFailed("listener cancelled"))
            default:
                break
            }
        }
        listener.newConnectionHandler = { [weak self] connection in
            self?.accept(connection)
        }
        listener.start(queue: queue)

        if state.semaphore.wait(timeout: .now() + 5) == .timedOut {
            listener.cancel()
            throw LanSyncServerError.startTimeout
        }
        let result = state.result()
        if let error = result.error {
            listener.cancel()
            throw error
        }
        guard let port = result.port else {
            listener.cancel()
            throw LanSyncServerError.listenerFailed("no bound port")
        }

        let device = AssetOnlyJSONCodec.currentDeviceName()
        let qrJSON = Self.qrPayloadJSON(direction: direction, host: localIP,
                                        port: port, token: token, device: device)
        let info = LanSyncSessionInfo(
            url: "http://\(localIP):\(port)",
            token: token, direction: direction, qrPayloadJSON: qrJSON,
            localIP: localIP, port: port)
        sync {
            self.listener = listener
            self.activeDirection = direction
            self.activeToken = token
            self.payloadProvider = payloadProvider
            self.onReceivePayload = onReceivePayload
            self.onReceivePreview = onReceivePreview
        }
        return info
    }

    /// 停止服务并干净释放 listener 与所有连接（幂等）。
    public func stop() {
        sync {
            self.listener?.stateUpdateHandler = nil
            self.listener?.newConnectionHandler = nil
            self.listener?.cancel()
            self.listener = nil
            for connection in self.connections.values { connection.cancel() }
            self.connections.removeAll()
            self.activeDirection = nil
            self.activeToken = nil
            self.payloadProvider = nil
            self.onReceivePayload = nil
            self.onReceivePreview = nil
        }
    }

    private func sync<T>(_ body: () -> T) -> T {
        if DispatchQueue.getSpecific(key: queueKey) != nil {
            return body()
        }
        return queue.sync(execute: body)
    }

    // MARK: - HTTP connection handling

    private func accept(_ connection: NWConnection) {
        connections[ObjectIdentifier(connection)] = connection
        connection.start(queue: queue)
        receive(on: connection, buffer: Data())
    }

    private enum Evaluation {
        case needMore
        case respond(LanSyncHTTPResponse)
    }

    private func receive(on connection: NWConnection, buffer: Data) {
        connection.receive(minimumIncompleteLength: 1, maximumLength: 64 * 1024) {
            [weak self] data, _, isComplete, error in
            guard let self else {
                connection.cancel()
                return
            }
            var next = buffer
            if let data, !data.isEmpty { next.append(data) }
            switch self.evaluate(next) {
            case .respond(let response):
                self.send(response, on: connection)
            case .needMore:
                if isComplete || error != nil {
                    if next.isEmpty {
                        self.close(connection)
                    } else {
                        self.send(.json(status: 400, reason: "Bad Request",
                                        object: ["ok": false, "error": "bad_request"]),
                                  on: connection)
                    }
                } else {
                    self.receive(on: connection, buffer: next)
                }
            }
        }
    }

    private func evaluate(_ buffer: Data) -> Evaluation {
        let delimiter = Data("\r\n\r\n".utf8)
        guard let range = buffer.range(of: delimiter) else { return .needMore }
        let headerData = buffer.subdata(in: buffer.startIndex..<range.lowerBound)
        guard let headerText = String(data: headerData, encoding: .utf8) else {
            return .respond(.json(status: 400, reason: "Bad Request",
                                  object: ["ok": false, "error": "bad_request"]))
        }
        let lines = headerText.components(separatedBy: "\r\n")
        guard let requestLine = lines.first else {
            return .respond(.json(status: 400, reason: "Bad Request",
                                  object: ["ok": false, "error": "bad_request"]))
        }
        let parts = requestLine.split(separator: " ", omittingEmptySubsequences: true)
        guard parts.count >= 2 else {
            return .respond(.json(status: 400, reason: "Bad Request",
                                  object: ["ok": false, "error": "bad_request"]))
        }
        let method = String(parts[0]).uppercased()
        let rawTarget = String(parts[1])
        let path = rawTarget.split(separator: "?", maxSplits: 1,
                                   omittingEmptySubsequences: false).first.map(String.init) ?? rawTarget
        var headers: [String: String] = [:]
        for line in lines.dropFirst() {
            guard let colon = line.firstIndex(of: ":") else { continue }
            let key = line[..<colon].trimmingCharacters(in: .whitespaces).lowercased()
            let value = line[line.index(after: colon)...]
                .trimmingCharacters(in: .whitespaces)
            headers[key] = value
        }
        let contentLength: Int
        if let raw = headers["content-length"] {
            guard let parsed = Int(raw), parsed >= 0 else {
                return .respond(.json(status: 400, reason: "Bad Request",
                                      object: ["ok": false, "error": "bad_request"]))
            }
            contentLength = parsed
        } else {
            contentLength = 0
        }
        let bodyStart = range.upperBound
        let available = buffer.endIndex - bodyStart
        if available < contentLength { return .needMore }
        let body: Data
        if contentLength > 0 {
            body = buffer.subdata(in: bodyStart..<(bodyStart + contentLength))
        } else {
            body = Data()
        }
        return .respond(route(method: method, path: path, headers: headers, body: body))
    }

    private func route(method: String, path: String, headers: [String: String],
                       body: Data) -> LanSyncHTTPResponse {
        guard path == "/api/v1/assets" else {
            return .json(status: 404, reason: "Not Found",
                         object: ["ok": false, "error": "not_found"])
        }
        guard method == "GET" || method == "POST" else {
            return .json(status: 405, reason: "Method Not Allowed",
                         object: ["ok": false, "error": "method_not_allowed"])
        }
        guard let expected = activeToken, !expected.isEmpty,
              headers["x-sync-token"] == expected else {
            return .json(status: 401, reason: "Unauthorized",
                         object: ["ok": false, "error": "unauthorized"])
        }
        if method == "GET" {
            guard activeDirection == .macToAndroid else {
                return .json(status: 403, reason: "Forbidden",
                             object: ["ok": false, "error": "forbidden_direction"])
            }
            guard let provider = payloadProvider else {
                return .json(status: 500, reason: "Internal Server Error",
                             object: ["ok": false, "error": "no_payload_provider"])
            }
            do {
                let data = try provider()
                return LanSyncHTTPResponse(status: 200, reason: "OK", body: data,
                                           contentType: "application/json")
            } catch {
                return .json(status: 500, reason: "Internal Server Error",
                             object: ["ok": false, "error": "payload_failed"])
            }
        }
        guard activeDirection == .androidToMac else {
            return .json(status: 403, reason: "Forbidden",
                         object: ["ok": false, "error": "forbidden_direction"])
        }
        do {
            let preview = try AssetOnlyJSONCodec.preview(body)
            if let callback = onReceivePreview {
                callback(preview, body)
            } else if let callback = onReceivePayload {
                callback(body)
            }
            return LanSyncHTTPResponse(
                status: 200, reason: "OK",
                body: Data("{\"ok\":true,\"status\":\"pending_confirmation\"}".utf8),
                contentType: "application/json")
        } catch {
            return .json(status: 400, reason: "Bad Request",
                         object: ["ok": false, "error": "invalid_payload"])
        }
    }

    private func send(_ response: LanSyncHTTPResponse, on connection: NWConnection) {
        let payload = response.serialized()
        connection.send(content: payload, completion: .contentProcessed { [weak self] _ in
            self?.close(connection)
        })
    }

    private func close(_ connection: NWConnection) {
        connections.removeValue(forKey: ObjectIdentifier(connection))
        connection.cancel()
    }

    // MARK: - Helpers

    private static func randomToken() -> String {
        var bytes = [UInt8](repeating: 0, count: 16)
        for i in bytes.indices { bytes[i] = UInt8.random(in: 0...255) }
        return bytes.map { String(format: "%02x", $0) }.joined()
    }

    private static func qrPayloadJSON(direction: LanSyncDirection, host: String,
                                      port: UInt16, token: String, device: String) -> String {
        let escaped = (try? JSONEncoder().encode(device)).flatMap { String(data: $0, encoding: .utf8) }
            ?? "\"\""
        return "{\"v\":1,\"dir\":\"\(direction.rawValue)\",\"host\":\"\(host)\"," +
            "\"port\":\(port),\"token\":\"\(token)\",\"device\":\(escaped)}"
    }

    private static func localIPv4() -> String {
        var ifaddr: UnsafeMutablePointer<ifaddrs>?
        guard getifaddrs(&ifaddr) == 0, let first = ifaddr else { return "127.0.0.1" }
        defer { freeifaddrs(ifaddr) }
        var best: (score: Int, ip: String)?
        var pointer: UnsafeMutablePointer<ifaddrs>? = first
        while let p = pointer {
            defer { pointer = p.pointee.ifa_next }
            let flags = p.pointee.ifa_flags
            guard (flags & UInt32(IFF_UP)) != 0,
                  (flags & UInt32(IFF_LOOPBACK)) == 0 else { continue }
            guard let addr = p.pointee.ifa_addr,
                  addr.pointee.sa_family == UInt8(AF_INET) else { continue }
            var hostname = [CChar](repeating: 0, count: Int(NI_MAXHOST))
            let length = socklen_t(addr.pointee.sa_len)
            let rc = getnameinfo(addr, length, &hostname, socklen_t(hostname.count),
                                 nil, 0, NI_NUMERICHOST)
            guard rc == 0 else { continue }
            let ip = String(cString: hostname)
            if ip.isEmpty || ip.hasPrefix("127.") { continue }
            let name = String(cString: p.pointee.ifa_name)
            let score: Int
            if name == "en0" { score = 0 }
            else if name == "en1" { score = 1 }
            else if ip.hasPrefix("169.254.") { score = 100 }
            else { score = 10 }
            if best == nil || score < best!.score {
                best = (score, ip)
            }
        }
        return best?.ip ?? "127.0.0.1"
    }
}
