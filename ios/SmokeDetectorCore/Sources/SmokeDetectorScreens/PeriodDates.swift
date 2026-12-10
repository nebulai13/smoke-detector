import Foundation

// The dates of a period and of a moment in the words of the app (slice 3; web: `periodEnds`, `dayMonthAndYear`,
// `dayAndMonthAt` of `web/src/app/dates.ts`). Plain dates (`YYYY-MM-DD`) are the server's word and never pass through
// the device's clock or zone; a moment (an instant) is said in the ACCOUNT's time zone (`Me.timeZone`), not the
// device's.

extension LocalDate {
    /// "22 November 2026", "22. November 2026". `nil` when `date` is no `YYYY-MM-DD` date.
    public static func dayMonthAndYear(_ date: String, language: Language) -> String? {
        nil // NOT BUILT YET
    }

    /// The two ends of a period, for "16 November to 22 November 2026": the end always with its year, the start only
    /// when its year differs ("28 December 2026" to "3 January 2027"). `nil` when either is no date.
    public static func periodEnds(startsOn: String, endsOn: String, language: Language) -> (from: String, to: String)? {
        nil // NOT BUILT YET
    }

    /// The day and the month of a moment (`2026-12-04T12:00:00Z`) in `timeZone` (an IANA name; one this device does
    /// not know falls back to UTC). `nil` when `instant` is no instant.
    public static func dayAndMonth(at instant: String, timeZone: String, language: Language) -> String? {
        nil // NOT BUILT YET
    }
}
