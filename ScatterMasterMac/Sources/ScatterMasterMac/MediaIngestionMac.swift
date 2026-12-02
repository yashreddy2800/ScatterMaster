import AppKit
import AVFoundation
import Foundation
import ScatterMasterCore
import Vision

public struct MacIngestedMediaResult: Sendable {
    public let extractedText: String
    public let source: CaptureSource
    public let mediaSummary: String
    public let engineLabel: String
}

/// Multimodal ingestion helper for macOS supporting Engine 3 keys across
/// Google Gemini, Groq Vision, OpenRouter, and OpenAI (multi-key failover + AVAssetImageGenerator
/// 4-frame sampling for video notes), with Apple Vision OCR as offline fallback.
public enum MacMediaIngestion {
    private static let maxInlineVideoBytes = 14 * 1024 * 1024

    public static func extractFromImage(
        url: URL,
        visionKeys: [String] = [],
        geminiApiKey: String = "",
        geminiModel: String = "gemini-2.5-flash"
    ) async -> MacIngestedMediaResult {
        guard let nsImage = NSImage(contentsOf: url) else {
            return MacIngestedMediaResult(
                extractedText: "Could not load image at \(url.lastPathComponent)",
                source: .photoOcr,
                mediaSummary: url.lastPathComponent,
                engineLabel: "Error"
            )
        }
        return await extractFromNSImage(
            image: nsImage,
            visionKeys: visionKeys,
            geminiApiKey: geminiApiKey,
            geminiModel: geminiModel
        )
    }

    public static func extractFromNSImage(
        image: NSImage,
        visionKeys: [String] = [],
        geminiApiKey: String = "",
        geminiModel: String = "gemini-2.5-flash"
    ) async -> MacIngestedMediaResult {
        let keys = mergedKeys(visionKeys: visionKeys, legacyKey: geminiApiKey)
        let cleanModel = geminiModel.replacingOccurrences(of: "models/", with: "").trimmingCharacters(in: .whitespacesAndNewlines)
        let modelName = cleanModel.isEmpty ? "gemini-2.5-flash" : cleanModel
        var lastError: String?

        if let jpegData = jpegData(from: image, maxDimension: 1280) {
            let prompt = "Transcribe all handwritten or printed notes from this photo accurately. " +
                "Preserve any dates, times, daily habits, or reward ideas verbatim. Return only the clean extracted text."
            for key in keys {
                do {
                    if key.hasPrefix("AIza") {
                        let text = try await callGeminiMultimodal(
                            prompt: prompt,
                            mimeType: "image/jpeg",
                            base64Data: jpegData.base64EncodedString(),
                            apiKey: key,
                            model: modelName
                        )
                        if !text.isEmpty {
                            return MacIngestedMediaResult(
                                extractedText: text,
                                source: .photoOcr,
                                mediaSummary: "Gemini Vision (\(text.count) chars)",
                                engineLabel: "Gemini Vision (\(modelName))"
                            )
                        }
                    } else if let (endpoint, openAiModel, label) = openAiCompatibleVisionConfig(for: key) {
                        let text = try await analyzeFramesOpenAiCompatible(
                            framesBase64: [jpegData.base64EncodedString()],
                            endpointUrl: endpoint,
                            model: openAiModel,
                            apiKey: key,
                            prompt: prompt
                        )
                        if !text.isEmpty {
                            return MacIngestedMediaResult(
                                extractedText: text,
                                source: .photoOcr,
                                mediaSummary: "\(label) (\(text.count) chars)",
                                engineLabel: "\(label) (\(openAiModel))"
                            )
                        }
                    }
                } catch {
                    lastError = error.localizedDescription
                }
            }
        }

        let ocrText = performAppleVisionOCR(image: image)
        let errSuffix = lastError.map { " · Engine 3: \($0)" }
            ?? (keys.isEmpty ? " · Add an Engine 2/3 Vision key in Settings" : "")
        let body = ocrText.isEmpty
            ? "Photo loaded — no legible text detected offline\(errSuffix). Type notes below."
            : ocrText
        return MacIngestedMediaResult(
            extractedText: body,
            source: .photoOcr,
            mediaSummary: "Apple Vision OCR (\(body.count) chars)\(errSuffix)",
            engineLabel: "Apple Vision OCR Fallback"
        )
    }

    public static func extractFromVideo(
        url: URL,
        visionKeys: [String] = [],
        geminiApiKey: String = "",
        geminiModel: String = "gemini-2.5-flash"
    ) async -> MacIngestedMediaResult {
        let asset = AVURLAsset(url: url)
        let durationSeconds = (try? await asset.load(.duration).seconds) ?? 0
        let safeSecs = max(1, Int(durationSeconds.rounded()))
        let durationLabel = String(format: "%02d:%02d", safeSecs / 60, safeSecs % 60)

        let metadata = (try? await asset.load(.commonMetadata)) ?? []
        let recordedDate = metadata
            .first { $0.commonKey == .commonKeyCreationDate }
            .flatMap { $0.value as? String }
            .map { String($0.prefix(10)) }

        let keys = mergedKeys(visionKeys: visionKeys, legacyKey: geminiApiKey)
        let cleanModel = geminiModel.replacingOccurrences(of: "models/", with: "").trimmingCharacters(in: .whitespacesAndNewlines)
        let modelName = cleanModel.isEmpty ? "gemini-2.5-flash" : cleanModel
        var lastError: String?

        // 1. Try Gemini inline video first for AIza keys (<= 14 MB)
        for key in keys where key.hasPrefix("AIza") {
            do {
                if let text = try await analyzeVideoWithGemini(url: url, apiKey: key, model: modelName, recordedDate: recordedDate),
                   !text.isEmpty
                {
                    return MacIngestedMediaResult(
                        extractedText: text,
                        source: .videoNote,
                        mediaSummary: "Gemini Video \(durationLabel)\(recordedDate.map { " · \($0)" } ?? "")",
                        engineLabel: "Gemini Multimodal (\(modelName))"
                    )
                }
            } catch {
                lastError = error.localizedDescription
            }
        }

        // 2. Sample 4 representative keyframes and run OpenAI-compatible Vision (Groq/OpenRouter/OpenAI)
        let sampledFrames = await sampleRepresentativeFramesBase64(asset: asset, durationSeconds: durationSeconds, count: 4)
        if !sampledFrames.isEmpty {
            let dateHint = recordedDate.map { " (recorded \($0))" } ?? ""
            let prompt = "These \(sampledFrames.count) sequential frames come from a \(durationLabel) video clip\(dateHint). " +
                "Extract any visible handwritten/printed notes, whiteboards, or key insights cleanly and concisely."
            for key in keys {
                guard !key.hasPrefix("AIza"), let (endpoint, openAiModel, label) = openAiCompatibleVisionConfig(for: key) else {
                    continue
                }
                do {
                    let text = try await analyzeFramesOpenAiCompatible(
                        framesBase64: sampledFrames,
                        endpointUrl: endpoint,
                        model: openAiModel,
                        apiKey: key,
                        prompt: prompt
                    )
                    if !text.isEmpty {
                        return MacIngestedMediaResult(
                            extractedText: text,
                            source: .videoNote,
                            mediaSummary: "\(label) · \(sampledFrames.count) frames · \(durationLabel)",
                            engineLabel: "\(label) (\(openAiModel))"
                        )
                    }
                } catch {
                    lastError = error.localizedDescription
                }
            }
        }

        let errHint = lastError.map { "Engine 3 error: \($0)" }
            ?? "Add an Engine 3 key (Gemini AIza..., Groq gsk_..., OpenAI sk-..., or OpenRouter sk-or-...) in Settings → AI & Prompt"
        let prefix = recordedDate.map { "Recorded \($0): " } ?? ""
        return MacIngestedMediaResult(
            extractedText: "\(prefix)Video note (\(durationLabel)) — cloud analysis unavailable (\(errHint)). Type or paste Spokenly transcript below.",
            source: .videoNote,
            mediaSummary: "Video \(durationLabel) · \(errHint)",
            engineLabel: "Offline Video Metadata"
        )
    }

    private static func mergedKeys(visionKeys: [String], legacyKey: String) -> [String] {
        (visionKeys + [legacyKey])
            .map { $0.trimmingCharacters(in: .whitespacesAndNewlines) }
            .filter { !$0.isEmpty }
            .reduce(into: [String]()) { acc, k in if !acc.contains(k) { acc.append(k) } }
    }

    private static func openAiCompatibleVisionConfig(for key: String) -> (String, String, String)? {
        if key.hasPrefix("gsk_") {
            return ("https://api.groq.com/openai/v1/chat/completions", "meta-llama/llama-4-scout-17b-16e-instruct", "Groq Vision")
        }
        if key.hasPrefix("sk-or-") {
            return ("https://openrouter.ai/api/v1/chat/completions", "google/gemini-2.0-flash-001", "OpenRouter Vision")
        }
        if key.hasPrefix("sk-") {
            return ("https://api.openai.com/v1/chat/completions", "gpt-4o-mini", "OpenAI Vision")
        }
        return nil
    }

    private static func sampleRepresentativeFramesBase64(
        asset: AVURLAsset,
        durationSeconds: Double,
        count: Int
    ) async -> [String] {
        let gen = AVAssetImageGenerator(asset: asset)
        gen.appliesPreferredTrackTransform = true
        gen.maximumSize = CGSize(width: 960, height: 960)
        let safeDur = max(durationSeconds, 1.0)
        var frames: [String] = []
        for idx in 1...count {
            let secs = safeDur * Double(idx) / Double(count + 1)
            let cmTime = CMTime(seconds: secs, preferredTimescale: 600)
            if let cgImg = try? gen.copyCGImage(at: cmTime, actualTime: nil) {
                let rep = NSBitmapImageRep(cgImage: cgImg)
                if let jpeg = rep.representation(using: .jpeg, properties: [.compressionFactor: 0.78]) {
                    frames.append(jpeg.base64EncodedString())
                }
            }
        }
        return frames
    }

    private static func jpegData(from image: NSImage, maxDimension: CGFloat) -> Data? {
        guard let tiff = image.tiffRepresentation,
              let rep = NSBitmapImageRep(data: tiff)
        else { return nil }
        let width = CGFloat(rep.pixelsWide)
        let height = CGFloat(rep.pixelsHigh)
        let maxSide = max(width, height)
        if maxSide <= maxDimension || width == 0 || height == 0 {
            return rep.representation(using: .jpeg, properties: [.compressionFactor: 0.82])
        }
        let scale = maxDimension / maxSide
        let targetSize = NSSize(width: max(1, width * scale), height: max(1, height * scale))
        let resized = NSImage(size: targetSize)
        resized.lockFocus()
        image.draw(in: NSRect(origin: .zero, size: targetSize), from: .zero, operation: .copy, fraction: 1.0)
        resized.unlockFocus()
        guard let rTiff = resized.tiffRepresentation,
              let rRep = NSBitmapImageRep(data: rTiff)
        else { return nil }
        return rRep.representation(using: .jpeg, properties: [.compressionFactor: 0.82])
    }

    private static func performAppleVisionOCR(image: NSImage) -> String {
        guard let cgImage = image.cgImage(forProposedRect: nil, context: nil, hints: nil) else {
            return ""
        }
        let request = VNRecognizeTextRequest()
        request.recognitionLevel = .accurate
        request.usesLanguageCorrection = true
        let handler = VNImageRequestHandler(cgImage: cgImage, options: [:])
        do {
            try handler.perform([request])
            let lines = (request.results ?? []).compactMap { $0.topCandidates(1).first?.string }
            return lines.joined(separator: "\n").trimmingCharacters(in: .whitespacesAndNewlines)
        } catch {
            return ""
        }
    }

    private static func analyzeVideoWithGemini(
        url: URL,
        apiKey: String,
        model: String,
        recordedDate: String?
    ) async throws -> String? {
        let data = try Data(contentsOf: url)
        guard data.count <= maxInlineVideoBytes else {
            throw NSError(domain: "ScatterVision", code: -1, userInfo: [NSLocalizedDescriptionKey: "Video >14 MB inline threshold on macOS"])
        }
        let mime = url.pathExtension.lowercased() == "mov" ? "video/quicktime" : "video/mp4"
        let dateHint = recordedDate.map { " (recorded \($0))" } ?? ""
        let prompt = "Analyze this uploaded video clip\(dateHint). Transcribe any spoken thoughts verbatim, extract handwritten or on-screen text, and preserve any dates, daily rituals, or milestone reward ideas mentioned. Return clean plain text."
        return try await callGeminiMultimodal(prompt: prompt, mimeType: mime, base64Data: data.base64EncodedString(), apiKey: apiKey, model: model)
    }

    private static func analyzeFramesOpenAiCompatible(
        framesBase64: [String],
        endpointUrl: String,
        model: String,
        apiKey: String,
        prompt: String
    ) async throws -> String {
        guard let url = URL(string: endpointUrl) else { throw URLError(.badURL) }
        var contentParts: [[String: Any]] = [["type": "text", "text": prompt]]
        for b64 in framesBase64.prefix(4) {
            contentParts.append([
                "type": "image_url",
                "image_url": ["url": "data:image/jpeg;base64,\(b64)"]
            ])
        }
        let payloadObj: [String: Any] = [
            "model": model,
            "messages": [["role": "user", "content": contentParts]],
            "temperature": 0.2
        ]
        var req = URLRequest(url: url)
        req.httpMethod = "POST"
        req.timeoutInterval = 35
        req.setValue("application/json", forHTTPHeaderField: "Content-Type")
        req.setValue("Bearer \(apiKey)", forHTTPHeaderField: "Authorization")
        if endpointUrl.contains("openrouter.ai") {
            req.setValue("https://scattermaster.app", forHTTPHeaderField: "HTTP-Referer")
            req.setValue("ScatterMasterMac", forHTTPHeaderField: "X-Title")
        }
        req.httpBody = try JSONSerialization.data(withJSONObject: payloadObj)
        let (data, resp) = try await URLSession.shared.data(for: req)
        guard let http = resp as? HTTPURLResponse, (200 ... 299).contains(http.statusCode) else {
            let code = (resp as? HTTPURLResponse)?.statusCode ?? 0
            throw NSError(domain: "ScatterVision", code: code, userInfo: [NSLocalizedDescriptionKey: "\(model) HTTP \(code)"])
        }
        guard let root = try JSONSerialization.jsonObject(with: data) as? [String: Any],
              let choices = root["choices"] as? [[String: Any]],
              let msg = choices.first?["message"] as? [String: Any],
              let content = msg["content"] as? String
        else { return "" }
        return content.trimmingCharacters(in: .whitespacesAndNewlines)
    }

    private static func callGeminiMultimodal(
        prompt: String,
        mimeType: String,
        base64Data: String,
        apiKey: String,
        model: String
    ) async throws -> String {
        struct Req: Encodable {
            struct Content: Encodable {
                struct Part: Encodable {
                    struct InlineData: Encodable { let mimeType: String; let data: String }
                    let text: String?
                    let inlineData: InlineData?
                }
                let parts: [Part]
            }
            let contents: [Content]
        }
        struct Resp: Decodable {
            struct Candidate: Decodable {
                struct Content: Decodable {
                    struct Part: Decodable { let text: String? }
                    let parts: [Part]?
                }
                let content: Content?
            }
            let candidates: [Candidate]?
        }

        guard let url = URL(string: "https://generativelanguage.googleapis.com/v1beta/models/\(model):generateContent") else {
            throw URLError(.badURL)
        }
        var req = URLRequest(url: url)
        req.httpMethod = "POST"
        req.timeoutInterval = 35
        req.setValue("application/json", forHTTPHeaderField: "Content-Type")
        req.setValue(apiKey, forHTTPHeaderField: "x-goog-api-key")
        let body = Req(contents: [.init(parts: [
            .init(text: prompt, inlineData: nil),
            .init(text: nil, inlineData: .init(mimeType: mimeType, data: base64Data)),
        ])])
        req.httpBody = try JSONEncoder().encode(body)

        let (data, resp) = try await URLSession.shared.data(for: req)
        guard let http = resp as? HTTPURLResponse, (200 ... 299).contains(http.statusCode) else {
            let code = (resp as? HTTPURLResponse)?.statusCode ?? 0
            throw NSError(domain: "ScatterVision", code: code, userInfo: [NSLocalizedDescriptionKey: "Gemini Vision HTTP \(code)"])
        }
        let decoded = try JSONDecoder().decode(Resp.self, from: data)
        return decoded.candidates?.first?.content?.parts?.compactMap(\.text).joined().trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
    }
}
