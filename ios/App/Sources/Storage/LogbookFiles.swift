// NOT COMPILED: this file was written on Linux; the app target has never been built. Foundation and `os` only. The
// first build on a Mac (`cd ios/App && xcodegen generate`, then build in Xcode) is its first check.
//
// Where the app keeps the logbooks (`FileLogbookStore` of the package, one file per user), and what it says when a
// logbook file could not be read.

import Foundation
import os
import SmokeDetectorCore
import SmokeDetectorScreens

enum LogbookFiles {
    private static let log = Logger(subsystem: Bundle.main.bundleIdentifier ?? "smoke-detector", category: "logbook")

    /// Application Support/Logbooks, excluded from backups: what waits there is for this device's next sync, and a
    /// backup restored on another device must not send it again from there.
    ///
    /// The exclusion is checked: when it cannot be set, that is reported (the files are still kept, and a restored
    /// backup would bring logs back that the server stores by id, so twice is harmless; but it is not what was meant).
    static func directory() throws -> URL {
        var directory = try FileManager.default
            .url(for: .applicationSupportDirectory, in: .userDomainMask, appropriateFor: nil, create: true)
            .appendingPathComponent("Logbooks", isDirectory: true)
        try FileManager.default.createDirectory(at: directory, withIntermediateDirectories: true)
        var values = URLResourceValues()
        values.isExcludedFromBackup = true
        do {
            try directory.setResourceValues(values)
        } catch {
            log.error("The logbooks could not be excluded from backups.")
        }
        return directory
    }

    /// Opens the logbook of `userId` (the package's `FileLogbookStore`). A file that could not be decoded is moved
    /// aside by the store and reported here once, with the fixed line of `StorageReport` (A5): never the file's name, a
    /// path or the user id.
    static func open(userId: String) throws -> any LogbookStore {
        try FileLogbookStore(userId: userId, directory: directory()) { _ in
            LoggerStorageReporter().report(.logsLost)
        }
    }

    /// Deletes the logbook files of `userId` without opening them (`AppModel.eraseLogbookFiles`, G1): the file, the
    /// ones moved aside and a temporary one left by a write. Throws only when one of them stays.
    static func erase(userId: String) throws {
        try FileLogbookStore.erase(userId: userId, directory: directory())
    }
}

/// What the app logs about its storage (`AppModel.storageReporter`): the fixed line of the report and nothing else.
struct LoggerStorageReporter: StorageReporter {
    private static let log = Logger(subsystem: Bundle.main.bundleIdentifier ?? "smoke-detector", category: "storage")

    func report(_ report: StorageReport) {
        Self.log.error("\(report.logLine, privacy: .public)")
    }
}
