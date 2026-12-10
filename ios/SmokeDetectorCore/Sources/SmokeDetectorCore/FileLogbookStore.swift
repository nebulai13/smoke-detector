import Foundation
#if canImport(Glibc)
import Glibc
#elseif canImport(Darwin)
import Darwin
#endif

// The logbook's storage in the app (HLD §6.5; protocol `LogbookStore`): one JSON file per user, instead of SwiftData.
// Foundation only, so it lives in the package and is tested on Linux (`FileLogbookStoreTests`, and the store contract
// that `InMemoryLogbookStore` meets too: `LogbookStoreContractTests`). It replaces the uncompiled copy in
// `ios/App/Sources/Storage/FileLogbookStore.swift` (deleted; the app uses this one; `defaultDirectory()` with its
// Apple-only backup flag stays in the app).
//
// What it does:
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
// - **A file that cannot be decoded** does not make the store throw for ever, and is never deleted: it is moved aside
//   (renamed: the same name with `.corrupt` at the end, or `.corrupt-2`, `.corrupt-3`, … when that exists; kept for a
//   person to look at), the store starts empty, `onUnreadable` is called once with where the file went, and
//   `takeLossNotice()` says `true` once (A5). **A file that cannot be READ** (permissions, an I/O error, the data
//   protection of a locked phone) is left exactly as it is and `init` throws: its logs may be fine, and the next open
//   tries again (A3). A directory that cannot be created, or a file that cannot be moved aside, makes `init` throw too.
// - **Writes** go to a temporary file of this store, `<file name>.tmp-<UUID>` in the same directory, renamed over the
//   file: a write cut off by a crash leaves the old file and at most a temporary file that `erase` knows.
// - **Erasing** (`erase()`, `erase(userId:directory:)`, A4) deletes the file, every file of this user moved aside and
//   the leftover temporary files; nothing of another user.
// - **`known` is pruned** (A6): settling forgets the ids of settled entries that have no other entry pending.

/// The `LogbookStore` of one user, kept in a file (see above).
public actor FileLogbookStore: LogbookStore {
    /// The version of the file this build writes.
    public static let fileVersion = 1

    /// The file of this store.
    public nonisolated let file: URL

    /// What the file holds. `known` and `kept` (and anything a later version adds) are optional when read.
    private struct Contents: Codable {
        var version = FileLogbookStore.fileVersion
        /// Oldest first: a new entry always has the highest `seq`.
        var outbox: [OutboxEntry] = []
        /// Never lowered, also not by `clear()`.
        var lastGivenSeq: Int64 = 0
        /// The ids the server may know: sent at least once, or corrected here.
        var known: Set<String> = []
        var kept: [Rejected] = []

        init() {}

        private enum CodingKeys: String, CodingKey {
            case version, outbox, lastGivenSeq, known, kept
        }

        init(from decoder: any Decoder) throws {
            let container = try decoder.container(keyedBy: CodingKeys.self)
            // A file without `version` is of the uncompiled app store: version 1.
            version = try container.decodeIfPresent(Int.self, forKey: .version) ?? 1
            outbox = try container.decode([OutboxEntry].self, forKey: .outbox)
            lastGivenSeq = try container.decode(Int64.self, forKey: .lastGivenSeq)
            known = try container.decodeIfPresent(Set<String>.self, forKey: .known) ?? []
            kept = try container.decodeIfPresent([Rejected].self, forKey: .kept) ?? []
            // The counter never goes behind what the outbox holds (a file written by hand, or by a build with a bug).
            lastGivenSeq = max(lastGivenSeq, outbox.map(\.seq).max() ?? 0)
        }
    }

    private var contents: Contents
    /// The store started empty because its file could not be decoded; said once by `takeLossNotice()`.
    private var lost = false

    /// The file of `userId`'s logbook in `directory`.
    public static func file(of userId: String, in directory: URL) -> URL {
        // The user id is a UUID (the server's): safe as a file name. Anything else is percent-encoded to be safe.
        let allowed = CharacterSet(charactersIn: "abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789-")
        let name = userId.addingPercentEncoding(withAllowedCharacters: allowed) ?? "user"
        return directory.appendingPathComponent("logbook-\(name).json")
    }

    /// Opens (or begins) the logbook file of `userId` in `directory`.
    /// - Parameter onUnreadable: Called once when an existing file could not be read or decoded and was moved aside,
    ///   with the place it was moved to.
    public init(userId: String, directory: URL, onUnreadable: (@Sendable (URL) -> Void)? = nil) throws {
        try FileManager.default.createDirectory(at: directory, withIntermediateDirectories: true)
        let file = Self.file(of: userId, in: directory)
        self.file = file
        guard FileManager.default.fileExists(atPath: file.path) else {
            contents = Contents()
            return
        }
        // A file that cannot be read is left as it is: this throws, and the next open tries again (A3).
        let data = try Data(contentsOf: file)
        do {
            contents = try JSONDecoder().decode(Contents.self, from: data)
        } catch {
            // Never deleted and never blocking: moved aside for a person to look at, and the logbook starts empty.
            let place = try Self.moveAside(file)
            contents = Contents()
            lost = true
            onUnreadable?(place)
        }
    }

    public func enqueue(_ item: LogItem, markKnown: Bool) async throws {
        try change { contents in
            contents.outbox.removeAll { $0.item.id == item.id }
            Self.append(item, to: &contents)
            if markKnown {
                contents.known.insert(item.id)
            }
        }
    }

    public func remove(id: String) async throws {
        try change { contents in
            let pending = contents.outbox.first { $0.item.id == id }
            if pending?.item.deleted == true {
                // Already a deletion on the way (a double tap): it stays as it is.
                return
            }
            if pending != nil {
                contents.outbox.removeAll { $0.item.id == id }
            }
            if contents.known.contains(id) || pending == nil {
                Self.append(.deletion(of: id), to: &contents)
            }
        }
    }

    public func pendingCount() async throws -> Int {
        contents.outbox.count
    }

    public func lastSeq() async throws -> Int64? {
        contents.outbox.last?.seq
    }

    public func takeBatch(after: Int64, upTo: Int64, limit: Int) async throws -> [OutboxEntry] {
        let batch = Array(contents.outbox.lazy.filter { $0.seq > after && $0.seq <= upTo }.prefix(limit))
        let unknown = batch.filter { !contents.known.contains($0.item.id) }
        if !unknown.isEmpty {
            try change { contents in
                for entry in unknown {
                    contents.known.insert(entry.item.id)
                }
            }
        }
        return batch
    }

    public func settle(removing seqs: [Int64], rejections: [Rejected]) async throws {
        let removing = Set(seqs)
        try change { contents in
            let settledIds = Set(contents.outbox.filter { removing.contains($0.seq) }.map(\.item.id))
            contents.outbox.removeAll { removing.contains($0.seq) }
            // A6: a settled id with nothing else pending is not kept as known (a later `remove` still sends a deletion
            // for an id that is neither pending nor known).
            let stillPending = Set(contents.outbox.map(\.item.id))
            contents.known.subtract(settledIds.subtracting(stillPending))
            for rejection in rejections {
                contents.kept.removeAll { $0.id == rejection.id }
                contents.kept.append(rejection)
            }
        }
    }

    public func rejections() async throws -> [Rejected] {
        contents.kept
    }

    public func dismissRejection(id: String) async throws {
        try change { contents in
            contents.kept.removeAll { $0.id == id }
        }
    }

    public func clear() async throws {
        try change { contents in
            contents.outbox = []
            contents.known = []
            contents.kept = []
        }
    }

    // MARK: - Inside

    /// Changes a copy, writes it whole, and takes it over only when the write succeeded.
    private func change(_ body: (inout Contents) -> Void) throws {
        var next = contents
        body(&next)
        next.version = Self.fileVersion
        let data = try JSONEncoder().encode(next)
        try Self.write(data, over: file)
        contents = next
    }

    /// Writes `data` to a temporary file of this store and renames it over `file` (one step on the file system).
    private static func write(_ data: Data, over file: URL) throws {
        let temporary = file.deletingLastPathComponent().appendingPathComponent("\(file.lastPathComponent).tmp-\(UUID().uuidString)")
        do {
            #if os(iOS) || os(watchOS) || os(tvOS) || os(visionOS)
            // Readable after the first unlock (not only while the device is unlocked), so that a background refresh can
            // send the outbox while the phone is locked; on disk it is encrypted until the first unlock after a boot.
            try data.write(to: temporary, options: [.withoutOverwriting, .completeFileProtectionUntilFirstUserAuthentication])
            #else
            try data.write(to: temporary, options: [.withoutOverwriting])
            #endif
            guard rename(temporary.path, file.path) == 0 else {
                throw CocoaError(.fileWriteUnknown)
            }
        } catch {
            try? FileManager.default.removeItem(at: temporary)
            throw error
        }
    }

    private static func append(_ item: LogItem, to contents: inout Contents) {
        contents.lastGivenSeq += 1
        contents.outbox.append(OutboxEntry(seq: contents.lastGivenSeq, item: item))
    }

    // MARK: - slice 4: what the audit of the dashboard round found (A3 to A6; see the comment at the top)

    /// See `LogbookStore.erase()`. Afterwards the store is empty in memory; a later write begins a new file.
    public func erase() async throws {
        // In memory first: whatever the disk does, nothing of it is sent or shown any more. The sequence is not lowered.
        contents.outbox = []
        contents.known = []
        contents.kept = []
        let directory = file.deletingLastPathComponent()
        try Self.eraseFiles(named: file.lastPathComponent, in: directory)
    }

    /// Deletes the logbook files of `userId` in `directory` without opening them (also a file that cannot be read):
    /// the file, every file moved aside and the leftover temporary files of this user. Missing files are no error.
    public static func erase(userId: String, directory: URL) throws {
        try eraseFiles(named: file(of: userId, in: directory).lastPathComponent, in: directory)
    }

    public func takeLossNotice() async -> Bool {
        defer { lost = false }
        return lost
    }

    public func pendingIds() async throws -> Set<String> {
        Set(contents.outbox.map(\.item.id))
    }

    private static func eraseFiles(named name: String, in directory: URL) throws {
        let names: [String]
        do {
            names = try FileManager.default.contentsOfDirectory(atPath: directory.path)
        } catch {
            // No directory: nothing to erase.
            guard FileManager.default.fileExists(atPath: directory.path) else {
                return
            }
            throw error
        }
        var failure: (any Error)?
        for candidate in names where candidate == name || candidate.hasPrefix(name + ".corrupt") || candidate.hasPrefix(name + ".tmp-") {
            do {
                try FileManager.default.removeItem(at: directory.appendingPathComponent(candidate))
            } catch {
                failure = error
            }
        }
        if let failure {
            throw failure
        }
    }

    /// Renames the file to `<name>.corrupt`, or `.corrupt-2`, `.corrupt-3`, … when that exists. Throws when it
    /// cannot be moved.
    private static func moveAside(_ file: URL) throws -> URL {
        var number = 1
        while true {
            let suffix = number == 1 ? ".corrupt" : ".corrupt-\(number)"
            let place = file.deletingLastPathComponent().appendingPathComponent(file.lastPathComponent + suffix)
            if !FileManager.default.fileExists(atPath: place.path) {
                try FileManager.default.moveItem(at: file, to: place)
                return place
            }
            number += 1
        }
    }
}
