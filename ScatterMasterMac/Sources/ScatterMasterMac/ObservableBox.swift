import SwiftUI

final class ObservableBox<T>: ObservableObject {
    let value: T
    init(_ value: T) { self.value = value }
}
