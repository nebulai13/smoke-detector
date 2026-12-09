import Foundation
#if canImport(FoundationNetworking)
import FoundationNetworking
#endif

// The network behind a small protocol (HLD §6.5): the session and the API send `HTTPRequest`s through an
// `HTTPTransport`. The app uses `URLSessionTransport`; the tests use a fake transport and open no socket.
//
// Different from the web core: there is no cookie anywhere. The web app lets the browser keep the refresh token
// in an `HttpOnly` cookie (`credentials: 'same-origin'`); a native app asks for `refreshIn: body` and sends the
// token in the JSON body of `/auth/refresh` and `/auth/logout` (`api/openapi.yaml`, `LoginRequest.refreshIn`,
// `RefreshTokenRequest`). A transport must therefore neither store nor send cookies.

/// What the core sends. Header names as the core writes them (`Authorization`, `Content-Type`, `Accept`).
public struct HTTPRequest: Sendable, Equatable {
    public var method: String
    public var url: URL
    public var headers: [String: String]
    public var body: Data?

    public init(method: String, url: URL, headers: [String: String] = [:], body: Data? = nil) {
        self.method = method
        self.url = url
        self.headers = headers
        self.body = body
    }
}

extension HTTPRequest: CustomStringConvertible, CustomDebugStringConvertible {
    /// Method and URL, and the names of the headers. Never the value of `Authorization` and never the body: a
    /// request printed to a log must not carry a token or a password (NFR-06).
    public var description: String {
        let names = headers.keys.sorted().joined(separator: ", ")
        let size = body.map { "\($0.count) bytes" } ?? "none"
        return "\(method) \(url.absoluteString) (headers: \(names.isEmpty ? "none" : names); body: \(size))"
    }

    /// The same as `description`.
    public var debugDescription: String { description }
}

/// An answer of the server, whatever its status.
public struct HTTPResponse: Sendable, Equatable {
    public var status: Int
    /// Header names as the server sent them: look them up without regard to case (`Retry-After`, `retry-after`).
    public var headers: [String: String]
    public var body: Data

    public init(status: Int, headers: [String: String] = [:], body: Data = Data()) {
        self.status = status
        self.headers = headers
        self.body = body
    }
}

extension HTTPResponse {
    /// A 2xx: what the web calls `response.ok`.
    var isSuccess: Bool { (200...299).contains(status) }

    /// The value of a header, its name compared without regard to case.
    func header(_ name: String) -> String? {
        let wanted = name.lowercased()
        return headers.first { $0.key.lowercased() == wanted }?.value
    }
}

/// Sends one request and returns the answer, whatever its status. Throws (any error) when there is no answer at
/// all: no connection, DNS failure, connection reset. The core turns such a throw into `NetworkError`.
///
/// A transport need not honour a time limit or cancellation: the core gives a request up after its time limit
/// itself (`NetworkError`), whether or not the transport stops.
public protocol HTTPTransport: Sendable {
    func send(_ request: HTTPRequest) async throws -> HTTPResponse
}

/// The transport of the app: `URLSession`, without cookies (`httpShouldSetCookies = false`, no cookie storage) and
/// without a cache (`urlCache = nil`; the server answers `Cache-Control: no-store` anyway).
///
/// Kept as small as it can be, because it is only compiled on Linux: it is exercised against a real server only on
/// a Mac or a device. Redirects are followed as `URLSession` does by default; the API does not redirect.
public struct URLSessionTransport: HTTPTransport {
    private let session: URLSession

    public init() {
        let configuration = URLSessionConfiguration.ephemeral
        configuration.httpShouldSetCookies = false
        configuration.httpCookieAcceptPolicy = .never
        configuration.httpCookieStorage = nil
        configuration.urlCache = nil
        configuration.requestCachePolicy = .reloadIgnoringLocalCacheData
        session = URLSession(configuration: configuration)
    }

    public func send(_ request: HTTPRequest) async throws -> HTTPResponse {
        var urlRequest = URLRequest(url: request.url)
        urlRequest.httpMethod = request.method
        urlRequest.httpShouldHandleCookies = false
        for (name, value) in request.headers {
            urlRequest.setValue(value, forHTTPHeaderField: name)
        }
        urlRequest.httpBody = request.body
        let (data, response) = try await session.data(for: urlRequest)
        guard let http = response as? HTTPURLResponse else {
            throw URLError(.badServerResponse)
        }
        var headers: [String: String] = [:]
        for (name, value) in http.allHeaderFields {
            if let name = name as? String, let value = value as? String {
                headers[name] = value
            }
        }
        return HTTPResponse(status: http.statusCode, headers: headers, body: data)
    }
}

/// Sends `request` and waits at most `timeout` for the answer (NFR-03). Everything without an answer becomes
/// `NetworkError`: a throw of the transport, and the time limit. A cancelled caller gets `CancellationError`.
///
/// The transport runs in a task of its own and is raced against a timer, and the first of the two to finish
/// answers. The loser is cancelled but not awaited: a transport that ignores cancellation (a request that hangs
/// in the network stack) cannot hold the caller, and with it a sync or a refresh, beyond the time limit. The web
/// core does the same with `Promise.race` (`send` in `web/src/core/api/errors.ts`).
func perform(_ request: HTTPRequest, via transport: any HTTPTransport, timeout: Duration) async throws -> HTTPResponse {
    let race = Race<HTTPResponse>()
    return try await withTaskCancellationHandler {
        try await withCheckedThrowingContinuation { continuation in
            race.start(continuation)
            race.add(Task {
                do {
                    race.finish(.success(try await transport.send(request)))
                } catch {
                    race.finish(.failure(NetworkError(reason: NetworkError.reason(for: error))))
                }
            })
            race.add(Task {
                // Cancelled: the answer came first, nothing to do.
                guard (try? await Task.sleep(for: timeout)) != nil else {
                    return
                }
                race.finish(.failure(NetworkError(reason: "no answer within \(timeout)")))
            })
            if Task.isCancelled {
                race.finish(.failure(CancellationError()))
            }
        }
    } onCancel: {
        race.finish(.failure(CancellationError()))
    }
}

/// The first result wins; the continuation is resumed exactly once, and the tasks of the race are cancelled then.
private final class Race<Value: Sendable>: @unchecked Sendable {
    private let lock = NSLock()
    private var continuation: CheckedContinuation<Value, any Error>?
    private var finished = false
    private var tasks: [Task<Void, Never>] = []

    func start(_ continuation: CheckedContinuation<Value, any Error>) {
        lock.withLock { self.continuation = continuation }
    }

    func add(_ task: Task<Void, Never>) {
        let alreadyOver = lock.withLock {
            tasks.append(task)
            return finished
        }
        if alreadyOver {
            task.cancel()
        }
    }

    func finish(_ result: Result<Value, any Error>) {
        let (continuation, tasks) = lock.withLock { () -> (CheckedContinuation<Value, any Error>?, [Task<Void, Never>]) in
            guard !finished, let continuation = self.continuation else {
                return (nil, [])
            }
            finished = true
            self.continuation = nil
            return (continuation, self.tasks)
        }
        guard let continuation else {
            return
        }
        continuation.resume(with: result)
        for task in tasks {
            task.cancel()
        }
    }
}
