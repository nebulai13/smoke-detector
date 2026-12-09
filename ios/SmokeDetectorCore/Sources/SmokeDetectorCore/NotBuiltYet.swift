// The core is declared before it is built (TDD, HLD §6.5): every body that is not written yet throws this
// error, so a test fails instead of crashing the whole test run.
//
// Accessors that cannot throw (`Session.status`, `Session.accessToken`, …) answer with a PLACEHOLDER chosen so
// that no test passes by accident. Every placeholder is marked `// NOT BUILT YET`. Remove this file once nothing
// refers to it any more.

/// Thrown by every part of the core that is declared but not built yet.
public struct NotBuiltYet: Error, CustomStringConvertible, Sendable {
    public let what: String

    public init(_ what: String = #function) {
        self.what = what
    }

    public var description: String { "not built yet: \(what)" }
}
