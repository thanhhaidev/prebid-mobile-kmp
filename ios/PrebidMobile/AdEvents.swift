// MARK: - Ad events (KMP only: the native SDKs have no ad event stream)

/// A closure listener for `AdEvents.shared.addListener(_:)`.
final class ClosureAdEventListener: NSObject, AdEventListener {
    let handler: (AdEvent) -> Void

    init(_ handler: @escaping (AdEvent) -> Void) {
        self.handler = handler
    }

    func onAdEvent(event: AdEvent) {
        handler(event)
    }
}

extension AdEvents {
    /// Adds a closure that hears every ad event on the main thread. Keep the returned listener to remove it with
    /// `removeListener(listener:)`.
    @discardableResult
    @objc public func addListener(_ handler: @escaping (AdEvent) -> Void) -> AdEventListener {
        let listener = ClosureAdEventListener(handler)
        addListener(listener: listener)
        return listener
    }
}
