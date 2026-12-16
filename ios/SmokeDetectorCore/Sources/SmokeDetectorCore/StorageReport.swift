// What the app reports about the device's storage (slice 4; the audit of the dashboard round, A4 and A5). A report is
// one of a few fixed cases, so that what is logged can never carry a file name, a path, a user id or anything of the
// logs: the app's `Logger` writes `logLine` and nothing else.

public enum StorageReport: String, Sendable, Equatable, CaseIterable {
    /// A logbook file could not be decoded: it was moved aside and the logbook started empty (the logs that waited in
    /// it are lost for the app).
    case logsLost
    /// What the device keeps of an account's logbook could not be deleted at a logout or an account deletion (the
    /// logbook could not be opened, or its files could not be removed).
    case eraseFailed

    /// The line the app logs: fixed words, the same for every user. Never a file name, a path or an id.
    public var logLine: String {
        switch self {
        case .logsLost:
            "A logbook file of this device could not be decoded: it was set aside, and the logs that waited in it are lost."
        case .eraseFailed:
            "What this device kept of an account's logs could not be deleted completely at a logout or an account deletion."
        }
    }
}
