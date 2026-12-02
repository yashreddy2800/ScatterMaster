import ScatterMasterCore
import SwiftUI

enum BucketTextHighlighter {
    /// Renders inline category word-span highlights inside a captured note using safe character indices.
    static func attributedText(rawText: String, spans: [BucketWordSpan]) -> AttributedString {
        var result = AttributedString(rawText)
        guard !spans.isEmpty else { return result }

        for span in spans {
            let bucket = span.bucket
            if bucket == .others { continue }

            let matchRange: Range<String.Index>? = {
                if span.startIndex >= 0,
                   span.endIndex > span.startIndex,
                   span.endIndex <= rawText.count,
                   let sIdx = rawText.index(rawText.startIndex, offsetBy: span.startIndex, limitedBy: rawText.endIndex),
                   let eIdx = rawText.index(rawText.startIndex, offsetBy: span.endIndex, limitedBy: rawText.endIndex),
                   sIdx < eIdx
                {
                    return sIdx..<eIdx
                }
                if !span.phrase.isEmpty {
                    return rawText.range(of: span.phrase, options: .caseInsensitive)
                }
                return nil
            }()

            guard let swiftRange = matchRange,
                  let attrLower = AttributedString.Index(swiftRange.lowerBound, within: result),
                  let attrUpper = AttributedString.Index(swiftRange.upperBound, within: result),
                  attrLower < attrUpper
            else { continue }

            result[attrLower..<attrUpper].foregroundColor = ScatterTheme.accent(for: bucket)
            result[attrLower..<attrUpper].backgroundColor = ScatterTheme.tint(for: bucket)
            result[attrLower..<attrUpper].font = .body.weight(.semibold)
        }
        return result
    }
}
