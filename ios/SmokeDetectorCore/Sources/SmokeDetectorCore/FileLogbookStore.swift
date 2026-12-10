import Foundation

// The logbook's storage in the app (HLD §6.5; protocol `LogbookStore`): one JSON file per user, instead of SwiftData.
// Foundation only, so it lives in the package and is tested on Linux (`FileLogbookStoreTests`, and the store contract
// that `InMemoryLogbookStore` meets too: `LogbookStoreContractTests`). It replaces the uncompiled copy in
// `ios/App/Sources/Storage/FileLogbookStore.swift`, which is to be DELETED when this one is built (the app then uses
// this one; `defaultDirectory()` with its Apple-only backup flag stays in the app).
//
// NOT BUILT YET: every body below is a placeholder. What it must do:
//
// - **One file per user**: `file(of:in:)`, `logbook-<userId percent-encoded>.json` in the directory (created when
//   missing). An actor: every call is one atomic step.
// - **Atomic and all-or-nothing**: a step that changes something works on a copy, writes the whole copy (`.atomic`: a
//   crash leaves the old file or the new one; on iOS with `.completeFileProtectionUntilFirstUserAuthentication`, so a
//   background refresh can read it after the first unlock) and only then takes it over. A write that fails throws and
//   changes nothing, in memory or on disk.
// - **The sequence never goes back**: `lastGivenSeq` is in the file and never lowered, also not by `clear()`; a new
//   store over the same file (a restart) goes on counting from it.
// - **Versioned**: the file holds `version` (`fileVersion`, 1 now) besides `outbox`, `lastGivenSeq`, `known` and
//   `kept`. A file without `version` reads as version 1 (the uncompiled app wrote none). `known` and `kept` are
//   optional when read (absent: empty): what a later version adds must be optional or defaulted the same way, so that a
//   file of an older build still opens. Members a newer build added are ignored.
// - **A file that cannot be read or decoded** does not make the store throw for ever, and is never deleted: it is
//   moved aside (renamed: the same name with `.corrupt` at the end, or `.corrupt-2`, `.corrupt-3`, … when that exists;
//   kept for a person to look at), the store starts empty, and `onUnreadable` is called once, with where the file went
//   (the app reports it). Only a directory that cannot be created or a file that cannot be moved aside makes `init`
//   throw.

/// The `LogbookStore` of one user, kept in a file (see above).
public actor FileLogbookStore: LogbookStore {
    /// The version of the file this build writes.
    public static let fileVersion = 1

    /// The file of this store.
    public nonisolated let file: URL

    /// The file of `userId`'s logbook in `directory`.
    public static func file(of userId: String, in directory: URL) -> URL {
        directory.appendingPathComponent("NOT-BUILT-YET") // NOT BUILT YET
    }

    /// Opens (or begins) the logbook file of `userId` in `directory`.
    /// - Parameter onUnreadable: Called once when an existing file could not be read or decoded and was moved aside,
    ///   with the place it was moved to.
    public init(userId: String, directory: URL, onUnreadable: (@Sendable (URL) -> Void)? = nil) throws {
        file = directory.appendingPathComponent("NOT-BUILT-YET") // NOT BUILT YET
    }

    public func enqueue(_ item: LogItem, markKnown: Bool) async throws {
        throw FileLogbookStoreNotBuilt() // NOT BUILT YET
    }

    public func remove(id: String) async throws {
        throw FileLogbookStoreNotBuilt() // NOT BUILT YET
    }

    public func pendingCount() async throws -> Int {
        throw FileLogbookStoreNotBuilt() // NOT BUILT YET
    }

    public func lastSeq() async throws -> Int64? {
        throw FileLogbookStoreNotBuilt() // NOT BUILT YET
    }

    public func takeBatch(after: Int64, upTo: Int64, limit: Int) async throws -> [OutboxEntry] {
        throw FileLogbookStoreNotBuilt() // NOT BUILT YET
    }

    public func settle(removing seqs: [Int64], rejections: [Rejected]) async throws {
        throw FileLogbookStoreNotBuilt() // NOT BUILT YET
    }

    public func rejections() async throws -> [Rejected] {
        throw FileLogbookStoreNotBuilt() // NOT BUILT YET
    }

    public func dismissRejection(id: String) async throws {
        throw FileLogbookStoreNotBuilt() // NOT BUILT YET
    }

    public func clear() async throws {
        throw FileLogbookStoreNotBuilt() // NOT BUILT YET
    }
}

/// NOT BUILT YET: what the placeholders throw. To be removed with them.
struct FileLogbookStoreNotBuilt: Error, CustomStringConvertible {
    var description: String { "FileLogbookStore is not built yet" }
}
