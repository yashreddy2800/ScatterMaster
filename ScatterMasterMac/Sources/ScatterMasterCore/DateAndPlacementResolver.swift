import Foundation

public struct DatePlacementResult: Sendable, Equatable {
    public let resolvedEpochMs: Int64
    public let resolvedLocalDate: String
    public let resolvedHour: Int
    public let mentionedDateCue: String?
    public let dateResolutionSummary: String
    public let relatedEntryIds: [String]
    public let placementSummary: String
}

public enum DateAndPlacementResolver {

    private static let stopWords: Set<String> = [
        "the", "and", "for", "with", "that", "this", "from", "into", "after", "before",
        "when", "once", "then", "about", "your", "have", "will", "just", "more", "some",
        "very", "only", "also", "today", "yesterday", "morning", "evening", "afternoon",
    ]

    public static func resolve(
        rawText: String,
        existingEntries: [CaptureEntry],
        rituals: [DailyRitual],
        rewards: [MilestoneReward],
        nowEpochMs: Int64 = Int64(Date().timeIntervalSince1970 * 1000),
        timeZone: TimeZone = .current
    ) -> DatePlacementResult {
        var calendar = Calendar(identifier: .gregorian)
        calendar.timeZone = timeZone

        let nowDate = Date(timeIntervalSince1970: TimeInterval(nowEpochMs) / 1000.0)
        var resolvedDayComponents = calendar.dateComponents([.year, .month, .day], from: nowDate)
        var dateCue: String?

        // 1. ISO date: 2026-11-28 or 2026/11/28
        if let m = firstMatch(#"\b(20\d{2})[-/](0?[1-9]|1[0-2])[-/](0?[1-9]|[12]\d|3[01])\b"#, in: rawText),
           let y = Int(m.groups[1]), let mo = Int(m.groups[2]), let d = Int(m.groups[3]),
           validDate(year: y, month: mo, day: d, calendar: calendar)
        {
            resolvedDayComponents = DateComponents(year: y, month: mo, day: d)
            dateCue = m.fullMatch
        }

        // 2. Month name first: Nov 28, December 2, 2026
        if dateCue == nil,
           let m = firstMatch(#"\b(jan(?:uary)?|feb(?:ruary)?|mar(?:ch)?|apr(?:il)?|may|jun(?:e)?|jul(?:y)?|aug(?:ust)?|sep(?:t(?:ember)?)?|oct(?:ober)?|nov(?:ember)?|dec(?:ember)?)\s+(\d{1,2})(?:st|nd|rd|th)?(?:,?\s*(20\d{2}))?\b"#, in: rawText),
           let mo = parseMonth(m.groups[1]), let d = Int(m.groups[2])
        {
            let currentYear = calendar.component(.year, from: nowDate)
            let y = Int(m.groups[3]) ?? currentYear
            if validDate(year: y, month: mo, day: d, calendar: calendar) {
                resolvedDayComponents = DateComponents(year: y, month: mo, day: d)
                dateCue = m.fullMatch
            }
        }

        // 3. Day first: 28 Nov 2026
        if dateCue == nil,
           let m = firstMatch(#"\b(\d{1,2})(?:st|nd|rd|th)?\s+(jan(?:uary)?|feb(?:ruary)?|mar(?:ch)?|apr(?:il)?|may|jun(?:e)?|jul(?:y)?|aug(?:ust)?|sep(?:t(?:ember)?)?|oct(?:ober)?|nov(?:ember)?|dec(?:ember)?)(?:,?\s*(20\d{2}))?\b"#, in: rawText),
           let d = Int(m.groups[1]), let mo = parseMonth(m.groups[2])
        {
            let currentYear = calendar.component(.year, from: nowDate)
            let y = Int(m.groups[3]) ?? currentYear
            if validDate(year: y, month: mo, day: d, calendar: calendar) {
                resolvedDayComponents = DateComponents(year: y, month: mo, day: d)
                dateCue = m.fullMatch
            }
        }

        // 4. Relative cues: yesterday, N days ago, last weekday, today
        if dateCue == nil {
            let lower = rawText.lowercased()
            if lower.contains("yesterday"),
               let yest = calendar.date(byAdding: .day, value: -1, to: nowDate)
            {
                resolvedDayComponents = calendar.dateComponents([.year, .month, .day], from: yest)
                dateCue = "yesterday"
            } else if let m = firstMatch(#"\b(\d+)\s+days?\s+ago\b"#, in: lower),
                      let days = Int(m.groups[1]),
                      let past = calendar.date(byAdding: .day, value: -min(days, 3650), to: nowDate)
            {
                resolvedDayComponents = calendar.dateComponents([.year, .month, .day], from: past)
                dateCue = m.fullMatch
            } else if let m = firstMatch(#"\blast\s+(monday|tuesday|wednesday|thursday|friday|saturday|sunday)\b"#, in: lower),
                      let targetDow = weekdayNumber(m.groups[1])
            {
                let past = previousWeekday(targetDow, before: nowDate, calendar: calendar)
                resolvedDayComponents = calendar.dateComponents([.year, .month, .day], from: past)
                dateCue = m.fullMatch
            } else if lower.contains("this morning") || lower.contains("tonight") || lower.contains("today") {
                dateCue = ["this morning", "tonight", "today"].first { lower.contains($0) }
            }
        }

        // Time resolution
        var hour = calendar.component(.hour, from: nowDate)
        var minute = calendar.component(.minute, from: nowDate)
        var timeCue: String?

        if let m = firstTimeMatch(in: rawText), let rawHour = Int(m.groups[1]) {
            let rawMin = Int(m.groups[2]) ?? 0
            let amPm = m.groups[3].lowercased()
            if (0...23).contains(rawHour), (0...59).contains(rawMin) {
                if amPm == "pm" && (1...11).contains(rawHour) {
                    hour = rawHour + 12
                } else if amPm == "am" && rawHour == 12 {
                    hour = 0
                } else {
                    hour = rawHour
                }
                minute = rawMin
                timeCue = m.fullMatch.trimmingCharacters(in: .whitespaces)
            }
        } else {
            let lower = rawText.lowercased()
            if lower.contains("dawn") || lower.contains("early morning") {
                hour = 6; minute = 15; timeCue = "dawn/early morning"
            } else if lower.contains("morning") {
                hour = 8; minute = 30; timeCue = "morning"
            } else if lower.contains("midday") || lower.contains("noon") || lower.contains("lunch") {
                hour = 12; minute = 30; timeCue = "midday"
            } else if lower.contains("afternoon") {
                hour = 15; minute = 30; timeCue = "afternoon"
            } else if lower.contains("evening") {
                hour = 19; minute = 30; timeCue = "evening"
            } else if lower.contains("night") || lower.contains("before bed") || lower.contains("tonight") {
                hour = 21; minute = 30; timeCue = "night"
            }
        }

        resolvedDayComponents.hour = hour
        resolvedDayComponents.minute = minute
        resolvedDayComponents.second = 0

        let resolvedDateObj: Date
        let resolvedEpoch: Int64
        if dateCue == nil && timeCue == nil {
            resolvedDateObj = nowDate
            resolvedEpoch = nowEpochMs
        } else {
            resolvedDateObj = calendar.date(from: resolvedDayComponents) ?? nowDate
            resolvedEpoch = Int64(resolvedDateObj.timeIntervalSince1970 * 1000)
        }

        let fmt = DateFormatter()
        fmt.calendar = calendar
        fmt.timeZone = timeZone
        fmt.dateFormat = "yyyy-MM-dd"
        let localDateStr = fmt.string(from: resolvedDateObj)

        let combinedCue = [dateCue, timeCue].compactMap { $0 }.joined(separator: " ")
        let mentionedCue: String? = combinedCue.isEmpty ? nil : combinedCue
        let dateSummary = mentionedCue.map {
            "Anchored to \(localDateStr) \(String(format: "%02d:%02d", hour, minute)) (\(TimeBlock.from(hour: hour).label)) from \"\($0)\"."
        } ?? "No past date mentioned; placed at current capture time (\(localDateStr))."

        // Contextual placement among existing thoughts
        let tokens = tokenize(rawText)
        let scored = existingEntries.compactMap { candidate -> (CaptureEntry, Int)? in
            let overlap = tokens.intersection(tokenize(candidate.rawText)).count
            let sameDate = candidate.localDate == localDateStr ? 1 : 0
            let score = overlap * 2 + sameDate
            return score >= 2 ? (candidate, score) : nil
        }.sorted(by: { $0.1 > $1.1 }).prefix(3)

        let relatedIds = scored.map { $0.0.id }
        let matchedRitual = rituals.first { !tokens.intersection(tokenize($0.title)).isEmpty }
        let matchedReward = rewards.first { !tokens.intersection(tokenize($0.title + " " + $0.milestoneTitle)).isEmpty }

        var parts: [String] = []
        if let firstMatch = scored.first?.0 {
            parts.append("Connects with \(scored.count) existing thought(s), nearest on \(firstMatch.localDate) (\"\(String(firstMatch.rawText.prefix(44)))...\")")
        }
        if let ritual = matchedRitual {
            parts.append("Relates to Daily Ritual \"\(String(ritual.title.prefix(40)))\"")
        }
        if let reward = matchedReward {
            parts.append("Aligns with Milestone Reward \"\(String(reward.title.prefix(40)))\"")
        }
        let sameDayCount = existingEntries.filter { $0.localDate == localDateStr }.count
        if parts.isEmpty && sameDayCount > 0 {
            parts.append("Grouped chronologically with \(sameDayCount) other capture(s) on \(localDateStr)")
        }

        let placementSummary = parts.isEmpty
            ? "Starts a fresh thread on \(localDateStr) (\(TimeBlock.from(hour: hour).label))."
            : parts.joined(separator: ". ") + "."

        return DatePlacementResult(
            resolvedEpochMs: resolvedEpoch,
            resolvedLocalDate: localDateStr,
            resolvedHour: hour,
            mentionedDateCue: mentionedCue,
            dateResolutionSummary: dateSummary,
            relatedEntryIds: relatedIds,
            placementSummary: placementSummary
        )
    }

    private struct RegexMatch {
        let fullMatch: String
        let groups: [String]
    }

    private static func firstMatch(_ pattern: String, in text: String) -> RegexMatch? {
        guard let regex = try? NSRegularExpression(pattern: pattern, options: [.caseInsensitive]) else { return nil }
        let nsRange = NSRange(text.startIndex..<text.endIndex, in: text)
        guard let match = regex.firstMatch(in: text, range: nsRange) else { return nil }
        var groups: [String] = []
        for idx in 0..<match.numberOfRanges {
            let r = match.range(at: idx)
            if r.location != NSNotFound, let sr = Range(r, in: text) {
                groups.append(String(text[sr]))
            } else {
                groups.append("")
            }
        }
        return RegexMatch(fullMatch: groups.first ?? "", groups: groups)
    }

    private static func firstTimeMatch(in text: String) -> RegexMatch? {
        guard let regex = try? NSRegularExpression(pattern: #"\b(\d{1,2})(?::(\d{2}))?\s*(am|pm)?\b"#, options: [.caseInsensitive]) else { return nil }
        let nsRange = NSRange(text.startIndex..<text.endIndex, in: text)
        for match in regex.matches(in: text, range: nsRange) {
            let hasColon = match.range(at: 2).location != NSNotFound
            let hasAmPm = match.range(at: 3).location != NSNotFound
            if hasColon || hasAmPm {
                var groups: [String] = []
                for idx in 0..<match.numberOfRanges {
                    let r = match.range(at: idx)
                    if r.location != NSNotFound, let sr = Range(r, in: text) {
                        groups.append(String(text[sr]))
                    } else {
                        groups.append("")
                    }
                }
                return RegexMatch(fullMatch: groups.first ?? "", groups: groups)
            }
        }
        return nil
    }

    private static func validDate(year: Int, month: Int, day: Int, calendar: Calendar) -> Bool {
        let comps = DateComponents(year: year, month: month, day: day)
        guard let d = calendar.date(from: comps) else { return false }
        let back = calendar.dateComponents([.year, .month, .day], from: d)
        return back.year == year && back.month == month && back.day == day
    }

    private static func parseMonth(_ token: String) -> Int? {
        switch String(token.lowercased().prefix(3)) {
        case "jan": 1
        case "feb": 2
        case "mar": 3
        case "apr": 4
        case "may": 5
        case "jun": 6
        case "jul": 7
        case "aug": 8
        case "sep": 9
        case "oct": 10
        case "nov": 11
        case "dec": 12
        default: nil
        }
    }

    private static func weekdayNumber(_ name: String) -> Int? {
        switch name.lowercased() {
        case "sunday": 1
        case "monday": 2
        case "tuesday": 3
        case "wednesday": 4
        case "thursday": 5
        case "friday": 6
        case "saturday": 7
        default: nil
        }
    }

    private static func previousWeekday(_ target: Int, before date: Date, calendar: Calendar) -> Date {
        let current = calendar.component(.weekday, from: date)
        var delta = current - target
        if delta <= 0 { delta += 7 }
        return calendar.date(byAdding: .day, value: -delta, to: date) ?? date
    }

    private static func tokenize(_ text: String) -> Set<String> {
        let cleaned = text.lowercased().replacingOccurrences(of: #"[^a-z0-9\s]"#, with: " ", options: .regularExpression)
        return Set(cleaned.split(whereSeparator: \.isWhitespace).map(String.init).filter { $0.count >= 3 && !stopWords.contains($0) })
    }
}
