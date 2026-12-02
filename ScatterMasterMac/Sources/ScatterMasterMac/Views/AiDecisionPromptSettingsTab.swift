import ScatterMasterCore
import SwiftUI

struct AiDecisionPromptSettingsTab: View {
    @Bindable var store: ScatterStore
    @Bindable var ui: SyncSettingsState

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 16) {
                // Spokenly note — Engine 1 intentionally omitted on macOS
                HStack(alignment: .top, spacing: 10) {
                    Image(systemName: "waveform.and.mic")
                        .font(.title3)
                        .foregroundStyle(ScatterTheme.ritualTeal)
                    VStack(alignment: .leading, spacing: 3) {
                        Text("Dictation Engine (External on macOS)")
                            .font(.subheadline.weight(.semibold))
                        Text("macOS uses Spokenly (NVIDIA Parakeet on Apple Silicon) externally into any composer field — Engine 1 speech keys are kept separate on Android only.")
                            .font(.caption)
                            .foregroundStyle(.secondary)
                    }
                }
                .padding(10)
                .frame(maxWidth: .infinity, alignment: .leading)
                .background(ScatterTheme.ritualTint)
                .clipShape(.rect(cornerRadius: 8))

                // Engine 2 · AI Decision & Rewording Multi-Key Pool
                VStack(alignment: .leading, spacing: 8) {
                    Text("Engine 2 · AI Classification & Rewording (Multi-Key Failover)")
                        .font(.headline)

                    HStack(spacing: 8) {
                        SecureField("Add / Verify Groq gsk_…, Gemini AIza…, OpenAI sk-…, or OpenRouter sk-or-… key", text: $ui.aiKey)
                            .textFieldStyle(.roundedBorder)
                        Button(store.isVerifyingAi ? "Verifying…" : "Verify & Add") {
                            let candidate = ui.aiKey
                            Task {
                                await store.addAiKey(candidate)
                            }
                        }
                        .buttonStyle(.borderedProminent)
                        .tint(ScatterTheme.indigo)
                        .disabled(ui.aiKey.trimmingCharacters(in: .whitespaces).isEmpty || store.isVerifyingAi)
                    }

                    Text(store.aiVerified ? "Primary Verified: \(store.aiProvider.displayName) — \(store.geminiModel)" : store.aiVerifyStatus)
                        .font(.caption.weight(.medium))
                        .foregroundStyle(store.aiVerified ? ScatterTheme.ritualTeal : .secondary)

                    if store.aiVerified && !store.aiAvailableModels.isEmpty {
                        Picker("Selected Model", selection: $store.geminiModel) {
                            ForEach(store.aiAvailableModels, id: \.self) { model in
                                Text(model).tag(model)
                            }
                        }
                        .onChange(of: store.geminiModel) { _, nextModel in
                            store.selectAiModel(nextModel)
                        }
                    }

                    if !store.effectiveAiKeys.isEmpty {
                        keyPoolList(
                            keys: store.effectiveAiKeys,
                            onPromote: { key in Task { await store.promoteAiKey(key) } },
                            onRemove: { key in
                                store.removeAiKey(key)
                                ui.aiKey = store.geminiApiKey
                            }
                        )
                    }

                    HStack(spacing: 10) {
                        if store.aiVerified {
                            Button("Re-analyze Pending Notes") {
                                Task { await store.reclassifyPendingEntries() }
                            }
                            .buttonStyle(.bordered)
                        }
                    }
                }

                Divider()

                // AI Rewording Config (synced with Android)
                VStack(alignment: .leading, spacing: 8) {
                    Text("AI Copy-Editor & Dictation Rewording")
                        .font(.headline)
                    Toggle("Auto-polish captured notes with Engine 2 AI (fixes punctuation & homophones)", isOn: $ui.rewordingEnabled)
                    TextField("Optional style instruction (synced across Android & Mac)", text: $ui.rewordingCustomPrompt)
                        .textFieldStyle(.roundedBorder)
                    HStack {
                        Spacer()
                        Button("Save Rewording Settings") {
                            store.setRewordingSettings(enabled: ui.rewordingEnabled, customPrompt: ui.rewordingCustomPrompt)
                        }
                        .buttonStyle(.bordered)
                    }
                }

                Divider()

                // Engine 3 · Multimodal Vision & OCR Multi-Key Pool
                VStack(alignment: .leading, spacing: 8) {
                    Text("Engine 3 · Photo OCR & Video Ingestion Vision Keys")
                        .font(.headline)
                    Text("Supports Gemini AIza…, Groq Vision gsk_…, OpenAI sk-…, & OpenRouter sk-or-…. Automatically inherits Engine 2 keys if none added.")
                        .font(.caption)
                        .foregroundStyle(.secondary)

                    HStack(spacing: 8) {
                        SecureField("Add dedicated Vision key (AIza… / gsk_… / sk-… / sk-or-…)", text: $ui.visionKey)
                            .textFieldStyle(.roundedBorder)
                        Button("Add Vision Key") {
                            store.addVisionKey(ui.visionKey)
                            ui.visionKey = ""
                        }
                        .buttonStyle(.bordered)
                        .disabled(ui.visionKey.trimmingCharacters(in: .whitespaces).isEmpty)
                    }

                    Text("Effective Engine 3 keys: \(store.effectiveVisionKeys.count) (\(store.visionVerifyStatus))")
                        .font(.caption.weight(.medium))
                        .foregroundStyle(store.effectiveVisionKeys.isEmpty ? Color.secondary : ScatterTheme.ritualTeal)

                    if !store.visionApiKeys.isEmpty {
                        keyPoolList(
                            keys: store.visionApiKeys,
                            onPromote: { key in store.promoteVisionKey(key) },
                            onRemove: { key in store.removeVisionKey(key) }
                        )
                    }
                }

                Divider()

                // Decision Prompt & Category Meanings
                VStack(alignment: .leading, spacing: 10) {
                    HStack {
                        Text("Decision Prompt & Category Meanings")
                            .font(.headline)
                        Spacer()
                        Button("Reset Defaults") {
                            store.resetDecisionPromptSettings()
                            ui.promptDraft = store.promptSettings
                        }
                        .buttonStyle(.bordered)
                        .controlSize(.small)
                    }

                    Text("Synced automatically across macOS and Android. Placeholders like `{{GRATITUDE_DEF}}` are injected when classifying.")
                        .font(.caption)
                        .foregroundStyle(.secondary)

                    definitionField("Daily Ritual Meaning", text: $ui.promptDraft.dailyRitualDefinition)
                    definitionField("Milestone Reward Meaning", text: $ui.promptDraft.milestoneRewardDefinition)
                    definitionField("High-Value Ideas Meaning", text: $ui.promptDraft.highValueIdeasDefinition)
                    definitionField("Gratitude Meaning", text: $ui.promptDraft.gratitudeDefinition)
                    definitionField("Others Meaning", text: $ui.promptDraft.othersDefinition)

                    Text("Decision Model Prompt Template")
                        .font(.subheadline.weight(.medium))
                    TextField("System prompt template…", text: $ui.promptDraft.promptTemplate, axis: .vertical)
                        .lineLimit(4...7)
                        .font(.system(.caption, design: .monospaced))
                        .textFieldStyle(.roundedBorder)

                    DisclosureGroup("Preview Rendered Prompt", isExpanded: $ui.showPromptPreview) {
                        Text(DecisionPromptConfig.buildSystemPrompt(settings: ui.promptDraft))
                            .font(.system(.caption2, design: .monospaced))
                            .textSelection(.enabled)
                            .padding(8)
                            .frame(maxWidth: .infinity, alignment: .leading)
                            .background(ScatterTheme.inset)
                            .clipShape(.rect(cornerRadius: 6))
                    }

                    HStack {
                        Spacer()
                        Button("Save Prompt & Meanings") {
                            store.saveDecisionPromptSettings(ui.promptDraft)
                        }
                        .buttonStyle(.borderedProminent)
                        .tint(ScatterTheme.indigo)
                    }
                }
            }
            .padding(16)
        }
    }

    @ViewBuilder
    private func keyPoolList(
        keys: [String],
        onPromote: @escaping (String) -> Void,
        onRemove: @escaping (String) -> Void
    ) -> some View {
        VStack(alignment: .leading, spacing: 6) {
            ForEach(Array(keys.enumerated()), id: \.offset) { index, key in
                let prov = MacAiProvider.detect(apiKey: key)
                let masked = key.count > 12 ? "\(key.prefix(6))••••\(key.suffix(4))" : key
                HStack(spacing: 8) {
                    Text(index == 0 ? "PRIMARY" : "BACKUP \(index)")
                        .font(.caption2.weight(.bold))
                        .foregroundStyle(index == 0 ? ScatterTheme.ritualTeal : ScatterTheme.graphite)
                        .padding(.horizontal, 6)
                        .padding(.vertical, 2)
                        .background(ScatterTheme.inset)
                        .clipShape(Capsule())
                    Text("\(prov.displayName) · \(masked)")
                        .font(.caption.monospaced())
                    Spacer()
                    if index > 0 {
                        Button("Make Primary") { onPromote(key) }
                            .buttonStyle(.borderless)
                            .font(.caption)
                    }
                    Button(role: .destructive) {
                        onRemove(key)
                    } label: {
                        Image(systemName: "trash")
                            .font(.caption)
                    }
                    .buttonStyle(.borderless)
                }
                .padding(.vertical, 3)
            }
        }
        .padding(8)
        .background(ScatterTheme.sheet)
        .overlay(RoundedRectangle(cornerRadius: 8).stroke(ScatterTheme.hairline, lineWidth: 1))
        .clipShape(.rect(cornerRadius: 8))
    }

    @ViewBuilder
    private func definitionField(_ title: String, text: Binding<String>) -> some View {
        VStack(alignment: .leading, spacing: 3) {
            Text(title).font(.caption.weight(.medium)).foregroundStyle(.secondary)
            TextField(title, text: text)
                .textFieldStyle(.roundedBorder)
        }
    }
}
