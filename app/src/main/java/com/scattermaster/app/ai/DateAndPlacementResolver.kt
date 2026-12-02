package com.scattermaster.app.ai

import com.scattermaster.app.data.model.CaptureEntry
import com.scattermaster.app.data.model.DailyRitual
import com.scattermaster.app.data.model.MilestoneReward
import com.scattermaster.app.data.model.TimeBlock
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.Month
import java.time.ZoneId
import java.time.temporal.TemporalAdjusters

data class DatePlacementResult(
    val resolvedEpochMs: Long,
    val resolvedLocalDate: String,
    val resolvedHour: Int,
    val mentionedDateCue: String?,
    val dateResolutionSummary: String,
    val relatedEntryIds: List<String>,
    val placementSummary: String,
)

object DateAndPlacementResolver {

    private val isoDateRegex = Regex("""\b(20\d{2})[-/](0?[1-9]|1[0-2])[-/](0?[1-9]|[12]\d|3[01])\b""")
    private val monthNameFirstRegex = Regex(
        """\b(jan(?:uary)?|feb(?:ruary)?|mar(?:ch)?|apr(?:il)?|may|jun(?:e)?|jul(?:y)?|aug(?:ust)?|sep(?:t(?:ember)?)?|oct(?:ober)?|nov(?:ember)?|dec(?:ember)?)\s+(\d{1,2})(?:st|nd|rd|th)?(?:,?\s*(20\d{2}))?\b""",
        RegexOption.IGNORE_CASE,
    )
    private val dayFirstMonthRegex = Regex(
        """\b(\d{1,2})(?:st|nd|rd|th)?\s+(jan(?:uary)?|feb(?:ruary)?|mar(?:ch)?|apr(?:il)?|may|jun(?:e)?|jul(?:y)?|aug(?:ust)?|sep(?:t(?:ember)?)?|oct(?:ober)?|nov(?:ember)?|dec(?:ember)?)(?:,?\s*(20\d{2}))?\b""",
        RegexOption.IGNORE_CASE,
    )
    private val slashDateRegex = Regex("""\b(0?[1-9]|1[0-2])/(0?[1-9]|[12]\d|3[01])(?:/(20\d{2}|\d{2}))?\b""")
    private val daysAgoRegex = Regex("""\b(\d+)\s+days?\s+ago\b""", RegexOption.IGNORE_CASE)
    private val lastWeekdayRegex = Regex(
        """\blast\s+(monday|tuesday|wednesday|thursday|friday|saturday|sunday)\b""",
        RegexOption.IGNORE_CASE,
    )
    private val timeRegex = Regex("""\b(\d{1,2})(?::(\d{2}))?\s*(am|pm)?\b""", RegexOption.IGNORE_CASE)

    private val stopWords = setOf(
        "the", "and", "for", "with", "that", "this", "from", "into", "after", "before",
        "when", "once", "then", "about", "your", "have", "will", "just", "more", "some",
        "very", "only", "also", "today", "yesterday", "morning", "evening", "afternoon",
    )

    fun resolve(
        rawText: String,
        existingEntries: List<CaptureEntry>,
        rituals: List<DailyRitual>,
        rewards: List<MilestoneReward>,
        nowEpochMs: Long = System.currentTimeMillis(),
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): DatePlacementResult {
        val nowZoned = Instant.ofEpochMilli(nowEpochMs).atZone(zoneId)
        val today = nowZoned.toLocalDate()

        var resolvedDate: LocalDate = today
        var dateCue: String? = null

        isoDateRegex.find(rawText)?.let { m ->
            val y = m.groupValues[1].toInt()
            val mo = m.groupValues[2].toInt()
            val d = m.groupValues[3].toInt()
            runCatching { LocalDate.of(y, mo, d) }.getOrNull()?.let {
                resolvedDate = it
                dateCue = m.value
            }
        }

        if (dateCue == null) {
            monthNameFirstRegex.find(rawText)?.let { m ->
                val month = parseMonth(m.groupValues[1])
                val day = m.groupValues[2].toIntOrNull()
                val year = m.groupValues[3].toIntOrNull() ?: today.year
                if (month != null && day != null) {
                    runCatching { LocalDate.of(year, month, day) }.getOrNull()?.let {
                        resolvedDate = if (m.groupValues[3].isBlank() && it.isAfter(today.plusDays(7))) {
                            it.minusYears(1)
                        } else {
                            it
                        }
                        dateCue = m.value
                    }
                }
            }
        }

        if (dateCue == null) {
            dayFirstMonthRegex.find(rawText)?.let { m ->
                val day = m.groupValues[1].toIntOrNull()
                val month = parseMonth(m.groupValues[2])
                val year = m.groupValues[3].toIntOrNull() ?: today.year
                if (month != null && day != null) {
                    runCatching { LocalDate.of(year, month, day) }.getOrNull()?.let {
                        resolvedDate = it
                        dateCue = m.value
                    }
                }
            }
        }

        if (dateCue == null) {
            slashDateRegex.find(rawText)?.let { m ->
                val mo = m.groupValues[1].toInt()
                val d = m.groupValues[2].toInt()
                val yrRaw = m.groupValues[3]
                val year = when {
                    yrRaw.length == 4 -> yrRaw.toInt()
                    yrRaw.length == 2 -> 2000 + yrRaw.toInt()
                    else -> today.year
                }
                runCatching { LocalDate.of(year, mo, d) }.getOrNull()?.let {
                    resolvedDate = it
                    dateCue = m.value
                }
            }
        }

        if (dateCue == null) {
            val lower = rawText.lowercase()
            when {
                lower.contains("yesterday") -> {
                    resolvedDate = today.minusDays(1)
                    dateCue = "yesterday"
                }
                daysAgoRegex.containsMatchIn(lower) -> {
                    val m = daysAgoRegex.find(lower)!!
                    val days = m.groupValues[1].toLongOrNull()?.coerceIn(1, 3650) ?: 1L
                    resolvedDate = today.minusDays(days)
                    dateCue = m.value
                }
                lastWeekdayRegex.containsMatchIn(lower) -> {
                    val m = lastWeekdayRegex.find(lower)!!
                    val dow = DayOfWeek.valueOf(m.groupValues[1].uppercase())
                    resolvedDate = today.with(TemporalAdjusters.previous(dow))
                    dateCue = m.value
                }
                lower.contains("today") || lower.contains("this morning") || lower.contains("tonight") -> {
                    resolvedDate = today
                    dateCue = listOf("this morning", "tonight", "today").first { lower.contains(it) }
                }
            }
        }

        val lower = rawText.lowercase()
        var resolvedTime: LocalTime = nowZoned.toLocalTime()
        var timeCue: String? = null

        val explicitTime = timeRegex.findAll(rawText).firstOrNull { match ->
            val hasColon = match.groupValues[2].isNotBlank()
            val hasAmPm = match.groupValues[3].isNotBlank()
            hasColon || hasAmPm
        }
        if (explicitTime != null) {
            val rawHour = explicitTime.groupValues[1].toIntOrNull()
            val rawMin = explicitTime.groupValues[2].toIntOrNull() ?: 0
            val amPm = explicitTime.groupValues[3].lowercase()
            if (rawHour != null && rawHour in 0..23 && rawMin in 0..59) {
                val adjustedHour = when {
                    amPm == "pm" && rawHour in 1..11 -> rawHour + 12
                    amPm == "am" && rawHour == 12 -> 0
                    else -> rawHour
                }
                resolvedTime = LocalTime.of(adjustedHour, rawMin)
                timeCue = explicitTime.value.trim()
            }
        } else {
            when {
                lower.contains("dawn") || lower.contains("early morning") -> {
                    resolvedTime = LocalTime.of(6, 15)
                    timeCue = "dawn/early morning"
                }
                lower.contains("morning") -> {
                    resolvedTime = LocalTime.of(8, 30)
                    timeCue = "morning"
                }
                lower.contains("midday") || lower.contains("noon") || lower.contains("lunch") -> {
                    resolvedTime = LocalTime.of(12, 30)
                    timeCue = "midday"
                }
                lower.contains("afternoon") -> {
                    resolvedTime = LocalTime.of(15, 30)
                    timeCue = "afternoon"
                }
                lower.contains("evening") -> {
                    resolvedTime = LocalTime.of(19, 30)
                    timeCue = "evening"
                }
                lower.contains("night") || lower.contains("before bed") || lower.contains("tonight") -> {
                    resolvedTime = LocalTime.of(21, 30)
                    timeCue = "night"
                }
            }
        }

        val resolvedEpoch = if (dateCue == null && timeCue == null) {
            nowEpochMs
        } else {
            resolvedDate.atTime(resolvedTime).atZone(zoneId).toInstant().toEpochMilli()
        }

        val combinedCue = listOfNotNull(dateCue, timeCue).joinToString(" ").ifBlank { null }
        val dateSummary = if (combinedCue != null) {
            "Anchored to $resolvedDate ${"%02d:%02d".format(resolvedTime.hour, resolvedTime.minute)} (${TimeBlock.fromHour(resolvedTime.hour).label}) from \"$combinedCue\"."
        } else {
            "No past date mentioned; placed at current capture time ($resolvedDate)."
        }

        // Contextual placement among existing thoughts, rituals, and rewards
        val tokens = tokenize(rawText)
        val scoredMatches = existingEntries.map { candidate ->
            val overlap = tokens.intersect(tokenize(candidate.rawText)).size
            val sameDateBonus = if (candidate.localDate == resolvedDate.toString()) 1 else 0
            candidate to (overlap * 2 + sameDateBonus)
        }.filter { it.second >= 2 }
            .sortedByDescending { it.second }
            .take(3)

        val relatedIds = scoredMatches.map { it.first.id }
        val matchingRitual = rituals.firstOrNull { tokens.intersect(tokenize(it.title)).isNotEmpty() }
        val matchingReward = rewards.firstOrNull { tokens.intersect(tokenize(it.title + " " + it.milestoneTitle)).isNotEmpty() }

        val placementParts = buildList {
            if (scoredMatches.isNotEmpty()) {
                val lead = scoredMatches.first().first
                add("Connects with ${scoredMatches.size} existing thought(s), nearest on ${lead.localDate} (\"${lead.rawText.take(44)}...\")")
            }
            if (matchingRitual != null) {
                add("Relates to Daily Ritual \"${matchingRitual.title.take(40)}\"")
            }
            if (matchingReward != null) {
                add("Aligns with Milestone Reward \"${matchingReward.title.take(40)}\"")
            }
            val sameDayCount = existingEntries.count { it.localDate == resolvedDate.toString() }
            if (sameDayCount > 0 && isEmpty()) {
                add("Grouped chronologically with $sameDayCount other capture(s) on $resolvedDate")
            }
        }

        val placementSummary = if (placementParts.isEmpty()) {
            "Starts a fresh thread on $resolvedDate (${TimeBlock.fromHour(resolvedTime.hour).label})."
        } else {
            placementParts.joinToString(". ") + "."
        }

        return DatePlacementResult(
            resolvedEpochMs = resolvedEpoch,
            resolvedLocalDate = resolvedDate.toString(),
            resolvedHour = resolvedTime.hour,
            mentionedDateCue = combinedCue,
            dateResolutionSummary = dateSummary,
            relatedEntryIds = relatedIds,
            placementSummary = placementSummary,
        )
    }

    private fun tokenize(text: String): Set<String> =
        text.lowercase()
            .replace(Regex("[^a-z0-9\\s]"), " ")
            .split(Regex("\\s+"))
            .filter { it.length >= 3 && it !in stopWords }
            .toSet()

    private fun parseMonth(token: String): Month? = when (token.lowercase().take(3)) {
        "jan" -> Month.JANUARY
        "feb" -> Month.FEBRUARY
        "mar" -> Month.MARCH
        "apr" -> Month.APRIL
        "may" -> Month.MAY
        "jun" -> Month.JUNE
        "jul" -> Month.JULY
        "aug" -> Month.AUGUST
        "sep" -> Month.SEPTEMBER
        "oct" -> Month.OCTOBER
        "nov" -> Month.NOVEMBER
        "dec" -> Month.DECEMBER
        else -> null
    }
}
