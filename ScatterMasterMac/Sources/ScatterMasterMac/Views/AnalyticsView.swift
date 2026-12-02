import Charts
import ScatterMasterCore
import SwiftUI

struct AnalyticsView: View {
    @Bindable var store: ScatterStore
    @StateObject private var uiHolder = ObservableBox(AnalyticsState())

    private var ui: AnalyticsState { uiHolder.value }

    private var summary: TimeAnalyticsSummary {
        TimeAnalyticsEngine.summarize(items: store.capturesWithTraces, scope: ui.scope)
    }

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 18) {
                HStack(alignment: .firstTextBaseline) {
                    VStack(alignment: .leading, spacing: 2) {
                        Text("Thought Analytics")
                            .font(.system(.title2, design: .serif))
                            .foregroundStyle(ScatterTheme.ink)
                        Text("Distillation velocity, category balance, circadian peaks & AI synthesis.")
                            .font(.caption)
                            .foregroundStyle(ScatterTheme.graphite)
                    }
                    Spacer()
                    Picker("Window", selection: Binding(
                        get: { ui.scope },
                        set: { ui.scope = $0 }
                    )) {
                        ForEach(AnalyticsTimeScope.allCases) { opt in
                            Text(opt.rawValue).tag(opt)
                        }
                    }
                    .pickerStyle(.segmented)
                    .frame(maxWidth: 320)
                }

                // KPI Grid
                LazyVGrid(columns: [GridItem(.flexible()), GridItem(.flexible()), GridItem(.flexible()), GridItem(.flexible())], spacing: 12) {
                    kpiCard(
                        title: "Thoughts",
                        value: "\(summary.totalCaptures)",
                        subtitle: "\(summary.activeDaysCount) active days",
                        accent: ScatterTheme.indigo
                    )
                    kpiCard(
                        title: "Longest Streak",
                        value: "\(summary.longestStreakDays)d",
                        subtitle: "Continuous capture days",
                        accent: ScatterTheme.ritualTeal
                    )
                    kpiCard(
                        title: "Peak Window",
                        value: summary.peakTimeBlock?.label ?? "—",
                        subtitle: summary.peakHour.map { String(format: "Peak @ %02d:00", $0) } ?? "No hour peak",
                        accent: ScatterTheme.rewardBrass
                    )
                    kpiCard(
                        title: "Voice & AI",
                        value: "\(summary.voiceCaptures) / \(summary.aiAnalyzedCount)",
                        subtitle: "\(summary.mediaCaptures) photo/video OCR",
                        accent: ScatterTheme.ideaCobalt
                    )
                }

                // 5-Category Distribution Chart
                VStack(alignment: .leading, spacing: 10) {
                    Text("Bucket Breakdown")
                        .font(.headline)
                        .foregroundStyle(ScatterTheme.ink)

                    Chart(summary.bucketStats) { stat in
                        BarMark(
                            x: .value("Count", stat.count),
                            y: .value("Category", stat.bucket.displayName)
                        )
                        .foregroundStyle(ScatterTheme.accent(for: stat.bucket))
                        .annotation(position: .trailing) {
                            Text("\(stat.count) (\(Int(stat.fraction * 100))%)")
                                .font(.caption2.monospacedDigit())
                                .foregroundStyle(ScatterTheme.graphite)
                        }
                    }
                    .frame(height: 175)
                }
                .padding(14)
                .background(ScatterTheme.sheet)
                .overlay(RoundedRectangle(cornerRadius: 12).stroke(ScatterTheme.hairline, lineWidth: 1))
                .clipShape(.rect(cornerRadius: 12))

                // 14-Day Capture Velocity + 24-Hour Circadian Rhythm
                HStack(alignment: .top, spacing: 14) {
                    VStack(alignment: .leading, spacing: 10) {
                        Text("Last 14 Days Velocity")
                            .font(.headline)
                            .foregroundStyle(ScatterTheme.ink)
                        Chart(summary.dailyTrend) { day in
                            BarMark(
                                x: .value("Day", day.shortLabel),
                                y: .value("Captures", day.count)
                            )
                            .foregroundStyle(ScatterTheme.indigo.gradient)
                            .cornerRadius(4)
                        }
                        .frame(height: 170)
                    }
                    .padding(14)
                    .frame(maxWidth: .infinity)
                    .background(ScatterTheme.sheet)
                    .overlay(RoundedRectangle(cornerRadius: 12).stroke(ScatterTheme.hairline, lineWidth: 1))
                    .clipShape(.rect(cornerRadius: 12))

                    VStack(alignment: .leading, spacing: 10) {
                        Text("24-Hour Circadian Window")
                            .font(.headline)
                            .foregroundStyle(ScatterTheme.ink)
                        Chart(summary.hourlyStats) { h in
                            BarMark(
                                x: .value("Hour", h.hour),
                                y: .value("Rituals", h.ritualCount)
                            )
                            .foregroundStyle(ScatterTheme.ritualTeal)
                            BarMark(
                                x: .value("Hour", h.hour),
                                y: .value("Rewards", h.rewardCount)
                            )
                            .foregroundStyle(ScatterTheme.rewardBrass)
                            BarMark(
                                x: .value("Hour", h.hour),
                                y: .value("Ideas", h.ideaCount)
                            )
                            .foregroundStyle(ScatterTheme.ideaCobalt)
                            BarMark(
                                x: .value("Hour", h.hour),
                                y: .value("Gratitude", h.gratitudeCount)
                            )
                            .foregroundStyle(ScatterTheme.gratitudeRose)
                        }
                        .chartXScale(domain: 0...23)
                        .frame(height: 170)
                    }
                    .padding(14)
                    .frame(maxWidth: .infinity)
                    .background(ScatterTheme.sheet)
                    .overlay(RoundedRectangle(cornerRadius: 12).stroke(ScatterTheme.hairline, lineWidth: 1))
                    .clipShape(.rect(cornerRadius: 12))
                }

                if !summary.topTags.isEmpty {
                    VStack(alignment: .leading, spacing: 8) {
                        Text("Top Extracted Tags")
                            .font(.headline)
                            .foregroundStyle(ScatterTheme.ink)
                        HStack(spacing: 8) {
                            ForEach(summary.topTags) { tagStat in
                                Text("#\(tagStat.tag) · \(tagStat.count)")
                                    .font(.caption.weight(.medium))
                                    .foregroundStyle(ScatterTheme.indigo)
                                    .padding(.horizontal, 10)
                                    .padding(.vertical, 5)
                                    .background(ScatterTheme.inset)
                                    .clipShape(Capsule())
                            }
                        }
                    }
                }

                // AI Pattern Synthesis Card
                VStack(alignment: .leading, spacing: 10) {
                    HStack {
                        VStack(alignment: .leading, spacing: 2) {
                            Text("AI Pattern Synthesis")
                                .font(.headline)
                                .foregroundStyle(ScatterTheme.ink)
                            Text("Cross-analyzes timing windows, habits, ideas, and unlocked rewards.")
                                .font(.caption)
                                .foregroundStyle(ScatterTheme.graphite)
                        }
                        Spacer()
                        Button(store.isSynthesizing ? "Synthesizing…" : "Synthesize Insights") {
                            Task { await store.runSynthesis() }
                        }
                        .buttonStyle(.borderedProminent)
                        .tint(ScatterTheme.indigo)
                        .disabled(store.isSynthesizing)
                    }

                    if let report = store.synthesisReport {
                        Divider()
                        Text(report.headline)
                            .font(.subheadline.weight(.semibold))
                            .foregroundStyle(ScatterTheme.ink)
                        Text(report.timePatternInsight)
                            .font(.caption)
                            .foregroundStyle(ScatterTheme.graphite)
                        ForEach(report.suggestedActions, id: \.self) { action in
                            Label(action, systemImage: "arrow.right.circle.fill")
                                .font(.caption)
                                .foregroundStyle(ScatterTheme.ritualTeal)
                        }
                        Text("Engine: \(report.engine)")
                            .font(.caption2)
                            .foregroundStyle(ScatterTheme.graphite)
                    }
                }
                .padding(14)
                .background(ScatterTheme.sheet)
                .overlay(RoundedRectangle(cornerRadius: 12).stroke(ScatterTheme.hairline, lineWidth: 1))
                .clipShape(.rect(cornerRadius: 12))
            }
            .padding(24)
        }
        .background(ScatterTheme.canvas)
    }

    @ViewBuilder
    private func kpiCard(title: String, value: String, subtitle: String, accent: Color) -> some View {
        VStack(alignment: .leading, spacing: 4) {
            Text(title.uppercased())
                .font(.caption2.weight(.semibold))
                .foregroundStyle(ScatterTheme.graphite)
            Text(value)
                .font(.title2.weight(.bold).monospacedDigit())
                .foregroundStyle(accent)
            Text(subtitle)
                .font(.caption2)
                .foregroundStyle(ScatterTheme.graphite)
                .lineLimit(1)
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .padding(12)
        .background(ScatterTheme.sheet)
        .overlay(RoundedRectangle(cornerRadius: 12).stroke(ScatterTheme.hairline, lineWidth: 1))
        .clipShape(.rect(cornerRadius: 12))
    }
}
