import Foundation

/// Mirrors Android `DecisionPromptConfig.kt`: stores user-editable personal category definitions
/// and the exact prompt template sent to the AI judgment engine (no hardcoded meanings).
public enum DecisionPromptConfig {
    public static let placeholderDailyRitual = "{{DAILY_RITUAL_DEF}}"
    public static let placeholderMilestoneReward = "{{MILESTONE_REWARD_DEF}}"
    public static let placeholderHighValueIdeas = "{{HIGH_VALUE_IDEAS_DEF}}"
    public static let placeholderGratitude = "{{GRATITUDE_DEF}}"
    public static let placeholderOthers = "{{OTHERS_DEF}}"

    public static let defaultDailyRitualDef =
        "A recurring 1% habit, daily practice, routine cue, or attention boundary to cultivate regularly."

    public static let defaultMilestoneRewardDef =
        "A milestone-gated treat, celebration, purchase, milestone marker, or earned rest."

    public static let defaultHighValueIdeasDef =
        "An insightful concept, product/business/engineering leverage, mental model, creative breakthrough, or strategic hypothesis."

    public static let defaultGratitudeDef =
        "Expressions of gratitude, appreciation, thankfulness, acknowledging someone's kindness/help, blessings, or savoring a good moment."

    public static let defaultOthersDef =
        "Everyday reminders, logistics, neutral observations, errands, or anything that does not clearly fit the user's definitions above."

    public static let defaultPromptTemplate: String = """
    You are ScatterMaster's cross-referencing judgment engine. Classify a captured thought against the user's personal category definitions below. A complex thought CAN span multiple categories at once — NEVER slice or alter the thought text; instead tag ALL applicable buckets and quote the exact substring phrases corresponding to each category.

    Categories & User Definitions:
    - "DAILY_RITUAL": {{DAILY_RITUAL_DEF}}
    - "MILESTONE_REWARD": {{MILESTONE_REWARD_DEF}}
    - "HIGH_VALUE_IDEAS": {{HIGH_VALUE_IDEAS_DEF}}
    - "GRATITUDE": {{GRATITUDE_DEF}}
    - "OTHERS": {{OTHERS_DEF}}

    Rules:
    1. Never force an ordinary memo/errand into Ritual, Reward, Ideas, or Gratitude if it does not match; use "OTHERS".
    2. When a thought contains multiple themes (e.g., Gratitude + High-Value Idea + Daily Ritual), include ALL matching categories in "buckets" and set "bucket" to the strongest primary category.
    3. For every non-OTHERS category in "buckets", return 1+ entries in "spans" quoting the EXACT verbatim substring from the target thought so those words can be highlighted inline.
    4. Cross-reference neighboring timeline notes, existing Daily Rituals, and Milestone Rewards provided below when relevant.

    Return strict JSON with keys:
    - "bucket": primary category ("DAILY_RITUAL" | "MILESTONE_REWARD" | "HIGH_VALUE_IDEAS" | "GRATITUDE" | "OTHERS")
    - "buckets": array of all matching categories (e.g. ["GRATITUDE", "HIGH_VALUE_IDEAS"])
    - "spans": array of {"bucket": "<CATEGORY>", "phrase": "<exact verbatim substring from Target Thought>", "reason": "<short reason>"}
    - "confidence": number 0.0..1.0
    - "ritualScore": number 0.0..1.0
    - "rewardScore": number 0.0..1.0
    - "ideaScore": number 0.0..1.0
    - "gratitudeScore": number 0.0..1.0
    - "matchedSignals": array of 2-4 concise signal cues
    - "reasoningSummary": 1-2 sentences explaining the judgment
    - "crossReferencedEntryIds": array of exact related entry IDs (empty array if none)
    - "crossReferenceSummary": 1 sentence explaining how neighboring notes informed this judgment (or "")
    - "tags": up to 3 short lowercase tags
    """

    public static func buildSystemPrompt(settings: DecisionPromptSettings) -> String {
        let template = settings.promptTemplate.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
            ? defaultPromptTemplate
            : settings.promptTemplate
        return template
            .replacingOccurrences(of: placeholderDailyRitual, with: valueOrDefault(settings.dailyRitualDefinition, defaultDailyRitualDef))
            .replacingOccurrences(of: placeholderMilestoneReward, with: valueOrDefault(settings.milestoneRewardDefinition, defaultMilestoneRewardDef))
            .replacingOccurrences(of: placeholderHighValueIdeas, with: valueOrDefault(settings.highValueIdeasDefinition, defaultHighValueIdeasDef))
            .replacingOccurrences(of: placeholderGratitude, with: valueOrDefault(settings.gratitudeDefinition, defaultGratitudeDef))
            .replacingOccurrences(of: placeholderOthers, with: valueOrDefault(settings.othersDefinition, defaultOthersDef))
    }

    private static func valueOrDefault(_ val: String, _ fallback: String) -> String {
        let trimmed = val.trimmingCharacters(in: .whitespacesAndNewlines)
        return trimmed.isEmpty ? fallback : trimmed
    }

    private static let stopWords: Set<String> = [
        "with", "that", "this", "from", "have", "your", "when", "what", "does", "anything",
        "clear", "clearly", "such", "about", "into", "them", "they", "their", "regularly",
        "repeatedly", "earned", "everyday", "above", "mean", "means", "something", "someone",
        "things", "thought", "thoughts", "note", "notes", "category", "personal", "good",
    ]

    public static func customTerms(for bucket: BucketType, settings: DecisionPromptSettings) -> [String] {
        let text: String
        let baseDefault: String
        switch bucket {
        case .dailyRitual:
            text = settings.dailyRitualDefinition
            baseDefault = defaultDailyRitualDef
        case .milestoneReward:
            text = settings.milestoneRewardDefinition
            baseDefault = defaultMilestoneRewardDef
        case .highValueIdeas:
            text = settings.highValueIdeasDefinition
            baseDefault = defaultHighValueIdeasDef
        case .gratitude:
            text = settings.gratitudeDefinition
            baseDefault = defaultGratitudeDef
        case .others:
            text = settings.othersDefinition
            baseDefault = defaultOthersDef
        }
        guard text.trimmingCharacters(in: .whitespacesAndNewlines) != baseDefault else { return [] }
        return text
            .lowercased()
            .split(whereSeparator: { !$0.isLetter && !$0.isNumber && $0 != "-" })
            .map(String.init)
            .filter { $0.count >= 4 && !stopWords.contains($0) }
            .reduce(into: [String]()) { acc, w in if !acc.contains(w) { acc.append(w) } }
    }
}
