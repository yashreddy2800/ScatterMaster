import Foundation
import Network

/// Browses `_scattermaster-android._tcp` on the local Wi-Fi via `NWBrowser` and pushes
/// `SyncEnvelope` updates directly to discovered Android receivers (`AndroidLanSyncServer` port 8766)
/// so macOS captures/edits/deletions sync back to Android in under a second.
public final class AndroidPeerSyncClient: @unchecked Sendable {
    private let queue = DispatchQueue(label: "com.scattermaster.androidpeer.browser")
    private var browser: NWBrowser?
    private let lock = NSLock()
    private var discoveredEndpoints: [(name: String, endpoint: NWEndpoint)] = []

    public init() {}

    public func start(onPeersChanged: @escaping @Sendable ([String]) -> Void) {
        stop()
        let descriptor = NWBrowser.Descriptor.bonjour(type: "_scattermaster-android._tcp", domain: nil)
        let params = NWParameters.tcp
        let nwBrowser = NWBrowser(for: descriptor, using: params)
        nwBrowser.browseResultsChangedHandler = { [weak self] results, _ in
            guard let self else { return }
            let mapped: [(name: String, endpoint: NWEndpoint)] = results.compactMap { res in
                switch res.endpoint {
                case let .service(name, _, _, _):
                    return (name, res.endpoint)
                default:
                    return ("Android Peer", res.endpoint)
                }
            }
            self.lock.lock()
            self.discoveredEndpoints = mapped
            self.lock.unlock()
            onPeersChanged(mapped.map(\.name))
        }
        nwBrowser.start(queue: queue)
        browser = nwBrowser
    }

    public func stop() {
        browser?.cancel()
        browser = nil
        lock.lock()
        discoveredEndpoints = []
        lock.unlock()
    }

    public var currentPeerNames: [String] {
        lock.withLock { discoveredEndpoints.map(\.name) }
    }

    public func pushEnvelope(_ envelope: SyncEnvelope) async -> SyncEnvelope? {
        let targets = lock.withLock { discoveredEndpoints.map(\.endpoint) }
        guard let target = targets.first else { return nil }
        guard let bodyData = try? JSONEncoder().encode(envelope) else { return nil }

        return await withCheckedContinuation { continuation in
            let conn = NWConnection(to: target, using: .tcp)
            let box = SyncContinuationBox(continuation: continuation)

            conn.stateUpdateHandler = { state in
                switch state {
                case .ready:
                    var requestHeader = "POST /sync HTTP/1.1\r\n"
                    requestHeader += "Host: scattermaster-android.local\r\n"
                    requestHeader += "Content-Type: application/json\r\n"
                    requestHeader += "Content-Length: \(bodyData.count)\r\n"
                    requestHeader += "Connection: close\r\n\r\n"
                    var fullPayload = Data(requestHeader.utf8)
                    fullPayload.append(bodyData)

                    conn.send(content: fullPayload, completion: .contentProcessed { sendErr in
                        if sendErr != nil {
                            conn.cancel()
                            box.finish(nil)
                            return
                        }
                        Self.readAll(connection: conn, acc: Data()) { responseData in
                            conn.cancel()
                            guard let responseData,
                                  let sep = responseData.range(of: Data("\r\n\r\n".utf8))
                            else {
                                box.finish(nil)
                                return
                            }
                            let jsonBody = responseData[sep.upperBound...]
                            let decoded = try? JSONDecoder().decode(SyncEnvelope.self, from: Data(jsonBody))
                            box.finish(decoded)
                        }
                    })
                case .failed, .cancelled:
                    box.finish(nil)
                default:
                    break
                }
            }
            conn.start(queue: queue)

            queue.asyncAfter(deadline: .now() + 8.0) {
                conn.cancel()
                box.finish(nil)
            }
        }
    }

    private static func readAll(connection: NWConnection, acc: Data, completion: @escaping @Sendable (Data?) -> Void) {
        connection.receive(minimumIncompleteLength: 1, maximumLength: 65_536) { data, _, isComplete, error in
            var next = acc
            if let data { next.append(data) }
            if error != nil {
                completion(nil)
                return
            }
            if isComplete {
                completion(next)
            } else {
                readAll(connection: connection, acc: next, completion: completion)
            }
        }
    }
}

private final class SyncContinuationBox: @unchecked Sendable {
    private let lock = NSLock()
    private var continuation: CheckedContinuation<SyncEnvelope?, Never>?

    init(continuation: CheckedContinuation<SyncEnvelope?, Never>) {
        self.continuation = continuation
    }

    func finish(_ value: SyncEnvelope?) {
        lock.lock()
        let c = continuation
        continuation = nil
        lock.unlock()
        c?.resume(returning: value)
    }
}
