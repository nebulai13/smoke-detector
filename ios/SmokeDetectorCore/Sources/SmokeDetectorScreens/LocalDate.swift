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
        guard let (year, month, day) = parts(date) else {
            return nil
        }
        let (y, m, d) = civil(fromDays: daysFromCivil(year, month, day) + days)
        guard (1...9999).contains(y) else {
            return nil
        }
        return "\(padded(y, 4))-\(padded(m, 2))-\(padded(d, 2))"
    }

    /// The day and the month in the language of the app, as the web says them (`dayAndMonth` of `dates.ts`, `Intl`
    /// in UTC; English in the British order, as the German): `"30 November"`, `"30. November"`. `nil` when `date` is
    /// no `YYYY-MM-DD` date.
    public static func dayAndMonth(_ date: String, language: Language) -> String? {
        guard let (year, month, day) = parts(date) else {
            return nil
        }
        // Normalised as the web's `Date.UTC` does (a 31 April is the 1 May).
        let (_, m, d) = civil(fromDays: daysFromCivil(year, month, day))
        switch language {
        case .en: return "\(d) \(englishMonths[m - 1])"
        case .de: return "\(d). \(germanMonths[m - 1])"
        }
    }

    private static let englishMonths = ["January", "February", "March", "April", "May", "June", "July", "August", "September", "October", "November", "December"]
    private static let germanMonths = ["Januar", "Februar", "März", "April", "Mai", "Juni", "Juli", "August", "September", "Oktober", "November", "Dezember"]

    /// Year, month and day of `YYYY-MM-DD` (ASCII digits, a month 1 to 12, a day 1 to 31), `nil` otherwise.
    private static func parts(_ date: String) -> (Int, Int, Int)? {
        let scalars = Array(date.unicodeScalars)
        guard scalars.count == 10, scalars[4] == "-", scalars[7] == "-" else {
            return nil
        }
        func number(_ range: Range<Int>) -> Int? {
            var value = 0
            for scalar in scalars[range] {
                guard ("0"..."9").contains(scalar) else {
                    return nil
                }
                value = value * 10 + Int(scalar.value - 48)
            }
            return value
        }
        guard let year = number(0..<4), let month = number(5..<7), let day = number(8..<10),
              (1...12).contains(month), (1...31).contains(day)
        else {
            return nil
        }
        return (year, month, day)
    }

    /// Howard Hinnant's `days_from_civil`: days since 1970-01-01.
    private static func daysFromCivil(_ year: Int, _ month: Int, _ day: Int) -> Int {
        let y = month <= 2 ? year - 1 : year
        let era = (y >= 0 ? y : y - 399) / 400
        let yearOfEra = y - era * 400
        let dayOfYear = (153 * (month > 2 ? month - 3 : month + 9) + 2) / 5 + day - 1
        let dayOfEra = yearOfEra * 365 + yearOfEra / 4 - yearOfEra / 100 + dayOfYear
        return era * 146_097 + dayOfEra - 719_468
    }

    /// Howard Hinnant's `civil_from_days`.
    private static func civil(fromDays days: Int) -> (Int, Int, Int) {
        let shifted = days + 719_468
        let era = (shifted >= 0 ? shifted : shifted - 146_096) / 146_097
        let dayOfEra = shifted - era * 146_097
        let yearOfEra = (dayOfEra - dayOfEra / 1_460 + dayOfEra / 36_524 - dayOfEra / 146_096) / 365
        let dayOfYear = dayOfEra - (365 * yearOfEra + yearOfEra / 4 - yearOfEra / 100)
        let monthIndex = (5 * dayOfYear + 2) / 153
        let day = dayOfYear - (153 * monthIndex + 2) / 5 + 1
        let month = monthIndex < 10 ? monthIndex + 3 : monthIndex - 9
        return (yearOfEra + era * 400 + (month <= 2 ? 1 : 0), month, day)
    }

    private static func padded(_ value: Int, _ width: Int) -> String {
        let digits = String(value)
        return String(repeating: "0", count: max(0, width - digits.count)) + digits
    }
}

public enum NumberWords {
    /// A whole number in the language of the app, grouped as the web's `Intl.NumberFormat` groups it: `"12,500"`,
    /// `"12.500"`. For the numbers of the progress the view shows outside a `Phrase` (XP, level, freezes). Grouped by
    /// hand, not with a `NumberFormatter`, so that it says the same on every platform (Linux's Foundation differs).
    public static func format(_ number: Int, language: Language) -> String {
        let separator = language == .de ? "." : ","
        let digits = Array(String(number.magnitude))
        var grouped = ""
        for (index, digit) in digits.enumerated() {
            if index > 0, (digits.count - index) % 3 == 0 {
                grouped += separator
            }
            grouped.append(digit)
        }
        return number < 0 ? "-" + grouped : grouped
    }
}
