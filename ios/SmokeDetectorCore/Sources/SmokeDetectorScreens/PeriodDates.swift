import Foundation

// The dates of a period and of a moment in the words of the app (slice 3; web: `periodEnds`, `dayMonthAndYear`,
// `dayAndMonthAt` of `web/src/app/dates.ts`). Plain dates (`YYYY-MM-DD`) are the server's word and never pass through
// the device's clock or zone; a moment (an instant) is said in the ACCOUNT's time zone (`Me.timeZone`), not the
// device's.

extension LocalDate {
    /// "22 November 2026", "22. November 2026". `nil` when `date` is no `YYYY-MM-DD` date.
    public static func dayMonthAndYear(_ date: String, language: Language) -> String? {
        guard let (year, month, day) = parts(date), let dayAndMonth = dayAndMonth(date, language: language) else {
            return nil
        }
        // Normalised as `dayAndMonth` is (a 31 April is the 1 May, of the same year).
        let (y, _, _) = civil(fromDays: daysFromCivil(year, month, day))
        return "\(dayAndMonth) \(y)"
    }

    /// The two ends of a period, for "16 November to 22 November 2026": the end always with its year, the start only
    /// when its year differs ("28 December 2026" to "3 January 2027"). `nil` when either is no date.
    public static func periodEnds(startsOn: String, endsOn: String, language: Language) -> (from: String, to: String)? {
        guard let start = parts(startsOn), let end = parts(endsOn),
              let to = dayMonthAndYear(endsOn, language: language)
        else {
            return nil
        }
        let sameYear = start.0 == end.0
        guard let from = sameYear ? dayAndMonth(startsOn, language: language) : dayMonthAndYear(startsOn, language: language) else {
            return nil
        }
        return (from, to)
    }

    /// The day and the month of a moment (`2026-12-04T12:00:00Z`) in `timeZone` (an IANA name; one this device does
    /// not know falls back to UTC). `nil` when `instant` is no instant.
    public static func dayAndMonth(at instant: String, timeZone: String, language: Language) -> String? {
        let withFraction = ISO8601DateFormatter()
        withFraction.formatOptions = [.withInternetDateTime, .withFractionalSeconds]
        let plain = ISO8601DateFormatter()
        plain.formatOptions = [.withInternetDateTime]
        guard let moment = plain.date(from: instant) ?? withFraction.date(from: instant) else {
            return nil
        }
        var calendar = Calendar(identifier: .gregorian)
        calendar.timeZone = TimeZone(identifier: timeZone) ?? TimeZone(identifier: "UTC") ?? calendar.timeZone
        let parts = calendar.dateComponents([.year, .month, .day], from: moment)
        guard let year = parts.year, let month = parts.month, let day = parts.day else {
            return nil
        }
        return dayAndMonth("\(padded(year, 4))-\(padded(month, 2))-\(padded(day, 2))", language: language)
    }
}
