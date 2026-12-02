import Foundation

public struct StructuredPhysicalNoteItem: Sendable, Equatable {
    public let text: String
    public let localDate: String
    public let epochMs: Int64
    public let dayOfWeek: Int
}

/// Parses multi-date or single-date pasted physical notebook notes (`Date: 26/11/26` + `1.`, `2.`, ...).
/// Keeps indented or lettered sub-bullets (`a.`, `b.`, `-`) attached to their parent pointer and
/// returns `nil` when no explicit `Date:` header exists.
public enum StructuredPhysicalNoteParser {
    private static let dateHeaderRegex = try! NSRegularExpression(
        pattern: #"^\s*(?:[-*•>#]*\s*)?(?:date\s*[:\-]\s*)?(\d{1,4}[/-]\d{1,2}[/-]\d{2,4})\s*:?\s*$"#,
        options: [.caseInsensitive]
    )
    private static let dividerRegex = try! NSRegularExpression(
        pattern: #"^\s*[-—_=*]{3,}\s*$"#
    )
    private static let topNumberedRegex = try! NSRegularExpression(
        pattern: #"^\s*(\d{1,2})[.)]\s+(.+)$"#
    )

    public static func parseIfStructured(
        _ rawText: String,
        calendar: Calendar = .current
    ) -> [StructuredPhysicalNoteItem]? {
        var trimmed = rawText.trimmingCharacters(in: .whitespacesAndNewlines)
        if (trimmed.hasPrefix("\"") && trimmed.hasSuffix("\"")) ||
            (trimmed.hasPrefix("“") && trimmed.hasSuffix("”"))
        {
            trimmed = String(trimmed.dropFirst().dropLast()).trimmingCharacters(in: .whitespacesAndNewlines)
        }
        guard !trimmed.isEmpty else { return nil }

        let lines = trimmed.components(separatedBy: .newlines)
        let hasDateHeader = lines.contains { line in
            let clean = line.trimmingCharacters(in: .whitespaces)
            return matchesRegex(dateHeaderRegex, clean)
        }
        guard hasDateHeader else { return nil }

        var results: [StructuredPhysicalNoteItem] = []
        var currentDate: Date?
        var currentIsoDate: String = ""
        var currentPointLines: [String] = []
        var orderInDay: Int64 = 0

        func flushCurrentPoint() {
            guard let d = currentDate, !currentPointLines.isEmpty else { return }
            let body = currentPointLines.joined(separator: "\n").trimmingCharacters(in: .whitespacesAndNewlines)
            currentPointLines = []
            guard !body.isEmpty else { return }

            var comps = calendar.dateComponents([.year, .month, .day], from: d)
            comps.hour = 12
            comps.minute = 0
            comps.second = 0
            let noon = calendar.date(from: comps) ?? d
            let epochMs = Int64(noon.timeIntervalSince1970 * 1000) + (orderInDay * 1000)
            orderInDay += 1

            let weekday = calendar.component(.weekday, from: noon)
            let isoDow = weekday == 1 ? 7 : weekday - 1
            results.append(
                StructuredPhysicalNoteItem(
                    text: body,
                    localDate: currentIsoDate,
                    epochMs: epochMs,
                    dayOfWeek: isoDow
                )
            )
        }

        let df = DateFormatter()
        df.calendar = calendar
        df.dateFormat = "yyyy-MM-dd"

        for rawLine in lines {
            let lineTrimmed = rawLine.trimmingCharacters(in: .whitespaces)
            if matchesRegex(dividerRegex, lineTrimmed) {
                continue
            }

            if let dateToken = firstCaptureGroup(dateHeaderRegex, in: lineTrimmed),
               let parsed = parseDayFirstDate(dateToken, calendar: calendar)
            {
                flushCurrentPoint()
                currentDate = parsed
                currentIsoDate = df.string(from: parsed)
                orderInDay = 0
                continue
            }

            guard currentDate != nil else { continue }

            let isIndented = rawLine.hasPrefix("   ") || rawLine.hasPrefix("\t")
            if !isIndented,
               let pointBody = secondCaptureGroup(topNumberedRegex, in: rawLine)
            {
                flushCurrentPoint()
                currentPointLines.append(pointBody.trimmingCharacters(in: .whitespaces))
            } else {
                if lineTrimmed.isEmpty {
                    if let last = currentPointLines.last, !last.isEmpty {
                        currentPointLines.append("")
                    }
                } else {
                    currentPointLines.append(rawLine.replacingOccurrences(of: #"\s+$"#, with: "", options: .regularExpression))
                }
            }
        }

        flushCurrentPoint()
        return results.isEmpty ? nil : results
    }

    static func parseDayFirstDate(_ token: String, calendar: Calendar = .current) -> Date? {
        let parts = token.trimmingCharacters(in: .whitespaces)
            .split { $0 == "/" || $0 == "-" }
            .compactMap { Int($0) }
        guard parts.count == 3 else { return nil }
        let p0 = parts[0], p1 = parts[1], p2 = parts[2]

        if p0 >= 1900 {
            return makeDate(year: p0, month: p1, day: p2, calendar: calendar)
        }
        let year = p2 < 100 ? 2000 + p2 : p2
        // Prefer DD/MM/YY (e.g. 26/11/26 -> Nov 26, 2026; 01/12/26 -> Dec 1, 2026)
        if let dmy = makeDate(year: year, month: p1, day: p0, calendar: calendar) {
            return dmy
        }
        return makeDate(year: year, month: p0, day: p1, calendar: calendar)
    }

    private static func makeDate(year: Int, month: Int, day: Int, calendar: Calendar) -> Date? {
        guard (1...12).contains(month), (1...31).contains(day) else { return nil }
        var comps = DateComponents()
        comps.calendar = calendar
        comps.year = year
        comps.month = month
        comps.day = day
        guard let date = calendar.date(from: comps) else { return nil }
        let check = calendar.dateComponents([.year, .month, .day], from: date)
        guard check.year == year, check.month == month, check.day == day else { return nil }
        return date
    }

    private static func matchesRegex(_ regex: NSRegularExpression, _ text: String) -> Bool {
        let range = NSRange(text.startIndex..., in: text)
        return regex.firstMatch(in: text, range: range) != nil
    }

    private static func firstCaptureGroup(_ regex: NSRegularExpression, in text: String) -> String? {
        let range = NSRange(text.startIndex..., in: text)
        guard let match = regex.firstMatch(in: text, range: range),
              match.numberOfRanges > 1,
              let r = Range(match.range(at: 1), in: text)
        else { return nil }
        return String(text[r])
    }

    private static func secondCaptureGroup(_ regex: NSRegularExpression, in text: String) -> String? {
        let range = NSRange(text.startIndex..., in: text)
        guard let match = regex.firstMatch(in: text, range: range),
              match.numberOfRanges > 2,
              let r = Range(match.range(at: 2), in: text)
        else { return nil }
        return String(text[r])
    }
}
