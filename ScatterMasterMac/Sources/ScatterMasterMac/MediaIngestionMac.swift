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

public enum MacMediaIngestion {
    private static let maxInlineVideoBytes = 14 * 1024 * 1024

    public static func extractFromImage(
        url: URL,
        geminiApiKey: String,
        geminiModel: String
    ) async -> MacIngestedMediaResult {
        guard let image = NSImage(contentsOf: url) else {
            return MacIngestedMediaResult(
                extractedText: "",
                source: .photoOcr,
                mediaSummary: "Could not load image",
                engineLabel: "Error"
            )
        }
        return await extractFromNSImage(image: image, geminiApiKey: geminiApiKey, geminiModel: geminiModel)
    }

    public static func extractFromNSImage(
        image: NSImage,
        geminiApiKey: String,
        geminiModel: String
    ) async -> MacIngestedMediaResult {
        let cleanKey = geminiApiKey.trimmingCharacters(in: .whitespacesAndNewlines)
        let model = geminiModel.replacingOccurrences(of: "models/", with: "").trimmingCharacters(in: .whitespacesAndNewlines)
        let activeModel = model.isEmpty ? "gemini-3.5-flash" : model

        if !cleanKey.isEmpty,
           let geminiText = await extractWithGeminiVision(image: image, apiKey: cleanKey, model: activeModel),
           !geminiText.isEmpty
        {
            return MacIngestedMediaResult(
                extractedText: geminiText,
                source: .photoOcr,
                mediaSummary: "Gemini 3 Photo Analysis (\(geminiText.count) chars)",
                engineLabel: "Gemini 3 Primary (\(activeModel))"
            )
        }

        let visionText = recognizeTextVision(image: image)
        let resolved = visionText.isEmpty
            ? "Notebook photo uploaded — no legible text auto-detected; type a quick note here."
            : visionText
        return MacIngestedMediaResult(
            extractedText: resolved,
            source: .photoOcr,
            mediaSummary: "Offline Apple Vision OCR (\(resolved.count) chars)",
            engineLabel: "Apple Vision Fallback"
        )
    }

    public static func extractFromVideo(
        url: URL,
        geminiApiKey: String = "",
        geminiModel: String = "gemini-3.5-flash"
    ) async -> MacIngestedMediaResult {
        let asset = AVURLAsset(url: url)
        let durationSeconds: Int
        if let dur = try? await asset.load(.duration) {
            durationSeconds = max(1, Int(CMTimeGetSeconds(dur).rounded()))
        } else {
            durationSeconds = 1
        }
        let durationLabel = String(format: "%02d:%02d", durationSeconds / 60, durationSeconds % 60)

        var recordedDateStr: String?
        if let creationItem = try? await asset.load(.creationDate),
           let dateVal = try? await creationItem.load(.dateValue)
        {
            let df = DateFormatter()
            df.dateFormat = "yyyy-MM-dd"
            recordedDateStr = df.string(from: dateVal)
        }

        let cleanKey = geminiApiKey.trimmingCharacters(in: .whitespacesAndNewlines)
        let activeModel = geminiModel.replacingOccurrences(of: "models/", with: "").trimmingCharacters(in: .whitespacesAndNewlines)
        let resolvedModel = activeModel.isEmpty ? "gemini-3.5-flash" : activeModel

        if !cleanKey.isEmpty,
           let cloudText = await analyzeVideoWithGemini(url: url, apiKey: cleanKey, model: resolvedModel, recordedDate: recordedDateStr),
           !cloudText.isEmpty
        {
            return MacIngestedMediaResult(
                extractedText: cloudText,
                source: .videoNote,
                mediaSummary: "Gemini 3 Video \(durationLabel)\(recordedDateStr.map { " · \($0)" } ?? "")",
                engineLabel: "Gemini 3 Primary (\(resolvedModel))"
            )
        }

        var frameText = ""
        let generator = AVAssetImageGenerator(asset: asset)
        generator.appliesPreferredTrackTransform = true
        let midTime = CMTime(seconds: Double(durationSeconds) / 2.0, preferredTimescale: 600)
        if let cgImage = try? await generator.image(at: midTime).image {
            frameText = recognizeTextVision(cgImage: cgImage)
        }

        let datePrefix = recordedDateStr.map { "Recorded \($0): " } ?? ""
        let body = frameText.isEmpty
            ? "\(datePrefix)Video scatterfocus note (\(durationLabel)) — summarize spoken reflection here"
            : "\(datePrefix)Video note (\(durationLabel)) — extracted frame text: \(frameText)"

        return MacIngestedMediaResult(
            extractedText: body,
            source: .videoNote,
            mediaSummary: "Video \(durationLabel)\(recordedDateStr.map { " · \($0)" } ?? "")",
            engineLabel: frameText.isEmpty ? "Offline Video Metadata Fallback" : "Offline Vision Frame OCR Fallback"
        )
    }

    private static func recognizeTextVision(image: NSImage) -> String {
        guard let cgImage = image.cgImage(forProposedRect: nil, context: nil, hints: nil) else {
            return ""
        }
        return recognizeTextVision(cgImage: cgImage)
    }

    private static func recognizeTextVision(cgImage: CGImage) -> String {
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
    ) async -> String? {
        guard let data = try? Data(contentsOf: url), data.count <= maxInlineVideoBytes else {
            return nil
        }
        let mime = url.pathExtension.lowercased() == "mov" ? "video/quicktime" : "video/mp4"
        let dateHint = recordedDate.map { " (recorded \($0))" } ?? ""
        let prompt = "Analyze this uploaded video clip\(dateHint). Transcribe any spoken thoughts verbatim, extract handwritten or on-screen text, and preserve any dates, daily rituals, or milestone reward ideas mentioned. Return clean plain text."
        return await callGeminiMultimodal(prompt: prompt, mimeType: mime, base64Data: data.base64EncodedString(), apiKey: apiKey, model: model)
    }

    private static func extractWithGeminiVision(image: NSImage, apiKey: String, model: String) async -> String? {
        guard let tiff = image.tiffRepresentation,
              let rep = NSBitmapImageRep(data: tiff),
              let jpeg = rep.representation(using: .jpeg, properties: [.compressionFactor: 0.82])
        else { return nil }

        let prompt = "Transcribe all handwritten or printed notes from this photo accurately. Preserve any dates, times, daily habits, or reward ideas verbatim. Return only the clean extracted text."
        return await callGeminiMultimodal(prompt: prompt, mimeType: "image/jpeg", base64Data: jpeg.base64EncodedString(), apiKey: apiKey, model: model)
    }

    private static func callGeminiMultimodal(
        prompt: String,
        mimeType: String,
        base64Data: String,
        apiKey: String,
        model: String
    ) async -> String? {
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

        guard let url = URL(string: "https://generativelanguage.googleapis.com/v1beta/models/\(model):generateContent") else { return nil }
        var req = URLRequest(url: url)
        req.httpMethod = "POST"
        req.timeoutInterval = 35
        req.setValue("application/json", forHTTPHeaderField: "Content-Type")
        req.setValue(apiKey, forHTTPHeaderField: "x-goog-api-key")
        let body = Req(contents: [.init(parts: [
            .init(text: prompt, inlineData: nil),
            .init(text: nil, inlineData: .init(mimeType: mimeType, data: base64Data)),
        ])])
        req.httpBody = try? JSONEncoder().encode(body)

        guard let (data, resp) = try? await URLSession.shared.data(for: req),
              let http = resp as? HTTPURLResponse, (200...299).contains(http.statusCode),
              let decoded = try? JSONDecoder().decode(Resp.self, from: data)
        else { return nil }

        return decoded.candidates?.first?.content?.parts?.compactMap(\.text).joined().trimmingCharacters(in: .whitespacesAndNewlines)
    }
}
