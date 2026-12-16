import Foundation
#if canImport(Glibc)
import Glibc
#elseif canImport(Darwin)
import Darwin
#endif

/// A tiny HTTP server on 127.0.0.1 (a port of its own), for the few tests of `URLSessionTransport`. It answers every
/// request with `answer(path)` (a whole HTTP/1.1 response, `Connection: close`) and notes the request line.
///
/// Loopback only: nothing leaves the machine, also in the Linux container. Why not a `URLProtocol` stub: on Linux
/// (`FoundationNetworking`) a stub is not used by a session it is not configured into, and reporting a redirect from
/// a stub (`wasRedirectedTo`) crashes the process (checked in `swift:6.1-noble`). A real socket exercises the real
/// HTTP stack instead.
final class LoopbackServer: @unchecked Sendable {
    let port: UInt16
    private let socketHandle: Int32
    private let lock = NSLock()
    private var lines: [String] = []

    /// The request lines it got (`POST /path HTTP/1.1`), in order.
    var requests: [String] {
        lock.withLock { lines }
    }

    init(answer: @escaping @Sendable (String) -> String) {
        #if canImport(Glibc)
        let handle = socket(AF_INET, Int32(SOCK_STREAM.rawValue), 0)
        #else
        let handle = socket(AF_INET, SOCK_STREAM, 0)
        #endif
        var yes: Int32 = 1
        setsockopt(handle, SOL_SOCKET, SO_REUSEADDR, &yes, socklen_t(MemoryLayout<Int32>.size))
        var address = sockaddr_in()
        address.sin_family = sa_family_t(AF_INET)
        address.sin_port = 0
        inet_pton(AF_INET, "127.0.0.1", &address.sin_addr)
        _ = withUnsafePointer(to: &address) {
            $0.withMemoryRebound(to: sockaddr.self, capacity: 1) { bind(handle, $0, socklen_t(MemoryLayout<sockaddr_in>.size)) }
        }
        listen(handle, 8)
        var bound = sockaddr_in()
        var length = socklen_t(MemoryLayout<sockaddr_in>.size)
        _ = withUnsafeMutablePointer(to: &bound) {
            $0.withMemoryRebound(to: sockaddr.self, capacity: 1) { getsockname(handle, $0, &length) }
        }
        port = UInt16(bigEndian: bound.sin_port)
        socketHandle = handle
        Thread.detachNewThread { [self] in
            while true {
                let client = accept(handle, nil, nil)
                if client < 0 {
                    return
                }
                var buffer = [UInt8](repeating: 0, count: 65_536)
                let count = read(client, &buffer, buffer.count)
                let text = count > 0 ? String(decoding: buffer[0..<count], as: UTF8.self) : ""
                let line = text.components(separatedBy: "\r\n").first ?? ""
                lock.withLock { lines.append(line) }
                let path = line.split(separator: " ").dropFirst().first.map(String.init) ?? ""
                let reply = Array(answer(path).utf8)
                _ = reply.withUnsafeBytes { write(client, $0.baseAddress, reply.count) }
                close(client)
            }
        }
    }

    func stop() {
        shutdown(socketHandle, Int32(SHUT_RDWR))
        close(socketHandle)
    }
}
