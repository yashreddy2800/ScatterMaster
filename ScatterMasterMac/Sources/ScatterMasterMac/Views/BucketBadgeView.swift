import ScatterMasterCore
import SwiftUI

struct BucketBadgeView: View {
    let bucket: BucketType
    var compact: Bool = true

    var body: some View {
        Text(compact ? bucket.shortLabel : bucket.displayName)
            .font(.caption.weight(.semibold))
            .foregroundStyle(ScatterTheme.accent(for: bucket))
            .padding(.horizontal, 7)
            .padding(.vertical, 2)
            .background(ScatterTheme.tint(for: bucket))
            .clipShape(.rect(cornerRadius: 6))
    }
}
