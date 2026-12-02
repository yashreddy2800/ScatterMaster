import Darwin
import Foundation
import Network

/// Embedded zero-config HTTP `/sync` listener + Bonjour `_scattermaster._tcp` advertiser so
/// Android (`NsdManager` / `LanSyncClient`) discovers and syncs directly with `ScatterMasterMac` over Wi-Fi.
public final class LanSyncServer: @unchecked Sendable {
    public static let defaultPort: UInt16 = 8765
    private var listener: NWListener?
    private let queue = DispatchQueue(label: "com.scattermaster.lansync.server")
    private let onSyncEnvelope: @Sendable (SyncEnvelope) async -> SyncEnvelope

    public init(onSyncEnvelope: @escaping @Sendable (SyncEnvelope) async -> SyncEnvelope) {
        self.onSyncEnvelope = onSyncEnvelope
    }

    public func start(
        onReady: @escaping @Sendable (String) -> Void,
        onError: @escaping @Sendable (String) -> Void
    ) {
        stop()
        do {
            let params = NWParameters.tcp
            params.allowLocalEndpointReuse = true
            let port = NWEndpoint.Port(rawValue: Self.defaultPort)!
            let listener = try NWListener(using: params, on: port)
            let displayName = Host.current().localizedName ?? "ScatterMaster Mac"
            listener.service = NWListener.Service(name: displayName, type: "_scattermaster._tcp")

            listener.stateUpdateHandler = { state in
                switch state {
                case .ready:
                    let ip = Self.localWifiIpv4() ?? "127.0.0.1"
                    onReady("http://\(ip):\(Self.defaultPort)")
                case let .failed(err):
                    onError("Wi-Fi sync server stopped: \(err.localizedDescription)")
                default:
                    break
                }
            }

            listener.newConnectionHandler = { [weak self] connection in
                self?.handle(connection: connection)
            }

            self.listener = listener
            listener.start(queue: queue)
        } catch {
            onError("Could not start Wi-Fi sync server: \(error.localizedDescription)")
        }
    }

    public func stop() {
        listener?.cancel()
        listener = nil
    }

    private func handle(connection: NWConnection) {
        connection.start(queue: queue)
        receiveLoop(connection: connection, buffer: Data())
    }

    private func receiveLoop(connection: NWConnection, buffer: Data) {
        connection.receive(minimumIncompleteLength: 1, maximumLength: 65_536) { [weak self] data, _, isComplete, error in
            guard let self else {
                connection.cancel()
                return
            }
            var next = buffer
            if let data { next.append(data) }

            if let separatorRange = next.range(of: Data("\r\n\r\n".utf8)) {
                let headerData = next[..<separatorRange.lowerBound]
                let headerText = String(data: headerData, encoding: .utf8) ?? ""
                let bodyStart = separatorRange.upperBound
                let contentLength = Self.parseContentLength(headers: headerText)

                if next.count - bodyStart >= contentLength {
                    let bodyData = next[bodyStart ..< (bodyStart + contentLength)]
                    let firstLine = headerText.split(separator: "\r\n").first.map(String.init) ?? ""
                    Task {
                        let responseBytes = await self.buildHttpResponse(requestLine: firstLine, body: Data(bodyData))
                        connection.send(content: responseBytes, completion: .contentProcessed { _ in
                            connection.cancel()
                        })
                    }
                    return
                }
            }

            if isComplete || error != nil {
                connection.cancel()
            } else {
                self.receiveLoop(connection: connection, buffer: next)
            }
        }
    }

    private func buildHttpResponse(requestLine: String, body: Data) async -> Data {
        if requestLine.hasPrefix("GET /health") {
            return Self.httpJson(status: "200 OK", json: Data(#"{"status":"ok"}"#.utf8))
        }
        if requestLine.hasPrefix("POST /sync") {
            do {
                let remote = try JSONDecoder().decode(SyncEnvelope.self, from: body)
                let merged = await onSyncEnvelope(remote)
                let encoder = JSONEncoder()
                encoder.outputFormatting = [.withoutEscapingSlashes]
                let responseJson = try encoder.encode(merged)
                return Self.httpJson(status: "200 OK", json: responseJson)
            } catch {
                let errJson = Data("{\"error\":\"\(error.localizedDescription)\"}".utf8)
                return Self.httpJson(status: "400 Bad Request", json: errJson)
            }
        }
        return Self.httpJson(status: "404 Not Found", json: Data(#"{"error":"Not Found"}"#.utf8))
    }

    private static func httpJson(status: String, json: Data) -> Data {
        let header = "HTTP/1.1 \(status)\r\nContent-Type: application/json; charset=utf-8\r\nContent-Length: \(json.count)\r\nConnection: close\r\n\r\n"
        var out = Data(header.utf8)
        out.append(json)
        return out
    }

    private static func parseContentLength(headers: String) -> Int {
        for line in headers.split(separator: "\r\n") {
            let parts = line.split(separator: ":", maxSplits: 1)
            if parts.count == 2 && parts[0].trimmingCharacters(in: .whitespaces).lowercased() == "content-length" {
                return Int(parts[1].trimmingCharacters(in: .whitespaces)) ?? 0
            }
        }
        return 0
    }

    public static func localWifiIpv4() -> String? {
        var ifaddr: UnsafeMutablePointer<ifaddrs>?
        guard getifaddrs(&ifaddr) == 0, let firstAddr = ifaddr else { return nil }
        defer { freeifaddrs(ifaddr) }

        var fallbackIp: String?
        var ptr: UnsafeMutablePointer<ifaddrs>? = firstAddr
        while let cur = ptr {
            let flags = Int32(cur.pointee.ifa_flags)
            let isUp = (flags & (IFF_UP | IFF_RUNNING)) == (IFF_UP | IFF_RUNNING)
            let isLoopback = (flags & IFF_LOOPBACK) != 0
            if isUp && !isLoopback, let addr = cur.pointee.ifa_addr, addr.pointee.sa_family == UInt8(AF_INET) {
                var hostname = [CChar](repeating: 0, count: Int(NI_MAXHOST))
                getnameinfo(addr, socklen_t(addr.pointee.sa_len), &hostname, socklen_t(hostname.count), nil, 0, NI_NUMERICHOST)
                let ip = String(cString: hostname)
                let name = String(cString: cur.pointee.ifa_name)
                if name == "en0" { return ip }
                if fallbackIp == nil { fallbackIp = ip }
            }
            ptr = cur.pointee.ifa_next
        }
        return fallbackIp
    }
}
