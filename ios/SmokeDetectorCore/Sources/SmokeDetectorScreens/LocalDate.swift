import Foundation

// Local days of the user as the server names them (`YYYY-MM-DD`), and numbers in the words of the app (web:
// `web/src/app/dates.ts`, `Intl.NumberFormat` in `ProgressPanel.tsx`).
//
// A day is worked out from the date string alone, NEVER from the clock or the time zone of the device: the user's day
// is the server's word (HLD §4.6 "Local days", §6.2 "The check-in"). So "yesterday" is the day before the server's
// today, also when the device's clock says another date (another zone, a clock that is wrong, the minutes around
// midnight).

public enum LocalDate {
    /// The day `days` after `date` (before it, for a negative number), in the proleptic Gregorian calendar, by the
    /// date string alone: `adding(-2, to: "2027-01-01")` is `"2026-12-30"`, `adding(1, to: "2028-02-28")` is
    /// `"2028-02-29"`. `nil` when `date` is no `YYYY-MM-DD` date.
    public static func adding(_ days: Int, to date: String) -> String? {
        nil // NOT BUILT YET
    }

    /// The day and the month in the language of the app, as the web says them (`dayAndMonth` of `dates.ts`, `Intl`
    /// in UTC; English in the British order, as the German): `"30 November"`, `"30. November"`. `nil` when `date` is
    /// no `YYYY-MM-DD` date.
    public static func dayAndMonth(_ date: String, language: Language) -> String? {
        nil // NOT BUILT YET
    }
}

public enum NumberWords {
    /// A whole number in the language of the app, grouped as the web's `Intl.NumberFormat` groups it: `"12,500"`,
    /// `"12.500"`. For the numbers of the progress the view shows outside a `Phrase` (XP, level, freezes).
    public static func format(_ number: Int, language: Language) -> String {
        "" // NOT BUILT YET
    }
}
