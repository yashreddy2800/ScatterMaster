package com.scattermaster.app.ingest

import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

data class StructuredPhysicalNoteItem(
    val text: String,
    val localDate: String,
    val epochMs: Long,
    val dayOfWeek: Int,
)

/**
 * Parses multi-date or single-date pasted physical notebook transcripts such as:
 *
 * ```
 * Date: 26/11/26
 * 1. First thought...
 *    - sub-bullet...
 * 2. Second thought...
 * ```
 *
 * Each numbered top-level pointer (`1.`, `2.`, `3.`, ...) becomes an individual note anchored to
 * that section's date (`YYYY-MM-DD`), while keeping indented/lettered sub-points (`a.`, `b.`, `-`)
 * attached to their parent pointer. Returns `null` when no explicit `Date:` header is present.
 */
object StructuredPhysicalNoteParser {
    private val dateHeaderRegex = Regex(
        """^\s*(?:[-*•>#]*\s*)?(?:date\s*[:\-]\s*)?(\d{1,4}[/-]\d{1,2}[/-]\d{2,4})\s*:?\s*$""",
        RegexOption.IGNORE_CASE,
    )
    private val dividerRegex = Regex("""^\s*[-—_=*]{3,}\s*$""")
    private val topNumberedRegex = Regex("""^\s*(\d{1,2})[.)]\s+(.+)$""")

    fun parseIfStructured(
        rawText: String,
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): List<StructuredPhysicalNoteItem>? {
        var trimmed = rawText.trim()
        if ((trimmed.startsWith("\"") && trimmed.endsWith("\"")) ||
            (trimmed.startsWith("“") && trimmed.endsWith("”"))
        ) {
            trimmed = trimmed.substring(1, trimmed.length - 1).trim()
        }
        if (trimmed.isEmpty()) return null

        val lines = trimmed.lines()
        val explicitDateHeaderCount = lines.count { line ->
            val clean = line.trim()
            (clean.startsWith("date", ignoreCase = true) && dateHeaderRegex.matches(clean)) ||
                dateHeaderRegex.matches(clean)
        }
        if (explicitDateHeaderCount == 0) return null

        val results = mutableListOf<StructuredPhysicalNoteItem>()
        var currentDate: LocalDate? = null
        var currentPointLines = mutableListOf<String>()
        var orderInDay = 0

        fun flushCurrentPoint() {
            val d = currentDate ?: return
            if (currentPointLines.isEmpty()) return
            // Collapse leading/trailing blank lines inside point while preserving internal paragraphs
            val body = currentPointLines
                .joinToString("\n")
                .trim()
            currentPointLines = mutableListOf()
            if (body.isBlank()) return

            val noonMs = d.atTime(LocalTime.NOON).atZone(zoneId).toInstant().toEpochMilli() + (orderInDay * 1000L)
            orderInDay++
            results += StructuredPhysicalNoteItem(
                text = body,
                localDate = d.toString(),
                epochMs = noonMs,
                dayOfWeek = d.dayOfWeek.value,
            )
        }

        for (rawLine in lines) {
            val lineTrimmed = rawLine.trim()

            if (dividerRegex.matches(lineTrimmed)) {
                continue
            }

            val dateMatch = dateHeaderRegex.matchEntire(lineTrimmed)
            if (dateMatch != null) {
                val parsedDate = parseDayFirstDate(dateMatch.groupValues[1])
                if (parsedDate != null) {
                    flushCurrentPoint()
                    currentDate = parsedDate
                    orderInDay = 0
                    continue
                }
            }

            if (currentDate == null) continue

            val numberedMatch = topNumberedRegex.matchEntire(rawLine)
            if (numberedMatch != null && !rawLine.startsWith("   ") && !rawLine.startsWith("\t")) {
                flushCurrentPoint()
                currentPointLines.add(numberedMatch.groupValues[2].trim())
            } else {
                if (lineTrimmed.isEmpty()) {
                    if (currentPointLines.isNotEmpty() && currentPointLines.last().isNotEmpty()) {
                        currentPointLines.add("")
                    }
                } else {
                    currentPointLines.add(rawLine.trimEnd())
                }
            }
        }

        flushCurrentPoint()
        return results.takeIf { it.isNotEmpty() }
    }

    internal fun parseDayFirstDate(token: String): LocalDate? {
        val parts = token.trim().split('/', '-').mapNotNull { it.toIntOrNull() }
        if (parts.size != 3) return null
        val p0 = parts[0]
        val p1 = parts[1]
        val p2 = parts[2]
        return if (p0 >= 1900) {
            // YYYY-MM-DD / YYYY/MM/DD
            runCatching { LocalDate.of(p0, p1, p2) }.getOrNull()
        } else {
            val year = if (p2 < 100) 2000 + p2 else p2
            // Prefer DD/MM/YY (e.g. 26/11/26 -> Nov 26, 2026, 01/12/26 -> Dec 1, 2026)
            runCatching { LocalDate.of(year, p1, p0) }.getOrNull()
                ?: runCatching { LocalDate.of(year, p0, p1) }.getOrNull()
        }
    }
}
