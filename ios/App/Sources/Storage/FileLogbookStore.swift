// NOT COMPILED IN THE APP on the build machine of step 9 (Linux: no Xcode). Foundation only: it was compiled and
// exercised on Linux in a throwaway package against the core (enqueue, remove, takeBatch, settle, clear, a restart),
// but it has no tests in the repository and has never run on a device. The first Mac build is its first real check.
//
// The logbook's storage in the app (HLD §6.5; protocol `LogbookStore` of the core): one JSON file per user in
// Application Support, instead of SwiftData. Why a file: the outbox of one user is small (a few hundred items at the
// very most), the protocol asks for atomic steps and a `seq` that is never given twice, and a whole-file write with
// `.atomic` gives both without a second persistence framework to learn on the first Mac build. To be revisited if the
// logbook ever holds much more than the outbox.

import Foundation
import SmokeDetectorCore

/// The `LogbookStore` of one user, kept in a file. An actor: every call is one atomic step (the protocol's rule).
/// Every step that changes something works on a copy, writes the copy to the file (atomically: a crash leaves the old
/// file or the new one, never half of one) and only then takes it over, so a failed write changes nothing and throws.
actor FileLogbookStore: LogbookStore {
    private struct Contents: Codable {
        /// Oldest first: a new entry always has the highest `seq`.
        var outbox: [OutboxEntry] = []
        /// Never lowered, also not by `clear()`: a `seq` is never given twice in the life of the store.
        var lastGivenSeq: Int64 = 0
        /// The ids the server may know: sent at least once, or corrected here.
        var known: Set<String> = []
        var kept: [Rejected] = []
    }

    private let file: URL
    private var contents: Contents

    /// Opens (or begins) the logbook file of `userId` in `directory`. Throws when an existing file cannot be read: a
    /// logbook that cannot be read must not be replaced by an empty one (the logs in it would be lost).
    init(userId: String, directory: URL) throws {
        try FileManager.default.createDirectory(at: directory, withIntermediateDirectories: true)
        // The user id is a UUID (the server's): safe as a file name. Anything else is encoded to be safe all the same.
        let name = userId.addingPercentEncoding(withAllowedCharacters: .alphanumerics.union(CharacterSet(charactersIn: "-"))) ?? "user"
        file = directory.appendingPathComponent("logbook-\(name).json")
        if FileManager.default.fileExists(atPath: file.path) {
            contents = try JSONDecoder().decode(Contents.self, from: Data(contentsOf: file))
        } else {
            contents = Contents()
        }
    }

    /// Where the logbooks of the app live: Application Support/Logbooks (not backed up to iCloud: what waits there is
    /// for this device's next sync).
    static func defaultDirectory() throws -> URL {
        var directory = try FileManager.default
            .url(for: .applicationSupportDirectory, in: .userDomainMask, appropriateFor: nil, create: true)
            .appendingPathComponent("Logbooks", isDirectory: true)
        try FileManager.default.createDirectory(at: directory, withIntermediateDirectories: true)
        var values = URLResourceValues()
        values.isExcludedFromBackup = true
        try? directory.setResourceValues(values)
        return directory
    }

    func enqueue(_ item: LogItem, markKnown: Bool) async throws {
        try change { contents in
            contents.outbox.removeAll { $0.item.id == item.id }
            Self.append(item, to: &contents)
            if markKnown {
                contents.known.insert(item.id)
            }
        }
    }

    func remove(id: String) async throws {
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

    func pendingCount() async throws -> Int {
        contents.outbox.count
    }

    func lastSeq() async throws -> Int64? {
        contents.outbox.last?.seq
    }

    func takeBatch(after: Int64, upTo: Int64, limit: Int) async throws -> [OutboxEntry] {
        let batch = Array(contents.outbox.lazy.filter { $0.seq > after && $0.seq <= upTo }.prefix(limit))
        try change { contents in
            for entry in batch {
                contents.known.insert(entry.item.id)
            }
        }
        return batch
    }

    func settle(removing seqs: [Int64], rejections: [Rejected]) async throws {
        let removing = Set(seqs)
        try change { contents in
            contents.outbox.removeAll { removing.contains($0.seq) }
            for rejection in rejections {
                contents.kept.removeAll { $0.id == rejection.id }
                contents.kept.append(rejection)
            }
        }
    }

    func rejections() async throws -> [Rejected] {
        contents.kept
    }

    func dismissRejection(id: String) async throws {
        try change { contents in
            contents.kept.removeAll { $0.id == id }
        }
    }

    func clear() async throws {
        try change { contents in
            contents.outbox = []
            contents.known = []
            contents.kept = []
        }
    }

    // MARK: - Inside

    /// Changes a copy, writes it, and takes it over only when the write succeeded.
    private func change(_ body: (inout Contents) -> Void) throws {
        var next = contents
        body(&next)
        let data = try JSONEncoder().encode(next)
        #if os(iOS)
        // Readable after the first unlock, so that a background refresh (`BGAppRefreshTask`) can send the outbox.
        try data.write(to: file, options: [.atomic, .completeFileProtectionUntilFirstUserAuthentication])
        #else
        try data.write(to: file, options: [.atomic])
        #endif
        contents = next
    }

    private static func append(_ item: LogItem, to contents: inout Contents) {
        contents.lastGivenSeq += 1
        contents.outbox.append(OutboxEntry(seq: contents.lastGivenSeq, item: item))
    }
}
