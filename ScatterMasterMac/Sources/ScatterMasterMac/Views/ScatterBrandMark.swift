import ScatterMasterCore
import SwiftUI

/// Matches the Android vector icon: warm paper squircle, indigo notebook slab, crisp ink strokes, teal dot.
struct ScatterBrandMark: View {
    var size: CGFloat = 24

    var body: some View {
        ZStack {
            RoundedRectangle(cornerRadius: size * 0.24)
                .fill(ScatterTheme.canvas)
                .overlay(
                    RoundedRectangle(cornerRadius: size * 0.24)
                        .stroke(ScatterTheme.hairline, lineWidth: max(0.75, size * 0.03))
                )

            RoundedRectangle(cornerRadius: size * 0.1)
                .fill(ScatterTheme.indigo)
                .frame(width: size * 0.52, height: size * 0.56)

            VStack(alignment: .leading, spacing: size * 0.09) {
                Capsule().fill(.white).frame(width: size * 0.30, height: max(1.5, size * 0.06))
                Capsule().fill(.white).frame(width: size * 0.36, height: max(1.5, size * 0.06))
                Capsule().fill(.white).frame(width: size * 0.22, height: max(1.5, size * 0.06))
            }
            .offset(x: -size * 0.02, y: -size * 0.02)

            Circle()
                .fill(ScatterTheme.ritualTeal)
                .frame(width: size * 0.17, height: size * 0.17)
                .offset(x: size * 0.13, y: size * 0.12)
        }
        .frame(width: size, height: size)
    }
}
