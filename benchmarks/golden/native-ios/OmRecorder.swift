import UIKit
import ObjectiveC

// Records the calls prebid-mobile-ios makes to the Open Measurement SDK, by wrapping the OMIDPrebidorg* methods, for
// the golden responses. The names match prebid-mobile-kmp's GoldenResponseTest, which records KMP's OpenMeasurement calls.

private let omLock = NSLock()
private var omLog: [String] = []

/// The OM SDK calls since the last call, in order.
func takeOmCalls() -> [String] {
    omLock.lock(); defer { omLock.unlock() }
    let calls = omLog
    omLog = []
    return calls
}

private func note(_ name: String) {
    omLock.lock(); omLog.append(name); omLock.unlock()
}

private func method(_ className: String, _ selector: String) -> Method? {
    guard let cls = NSClassFromString(className), let found = class_getInstanceMethod(cls, NSSelectorFromString(selector)) else {
        print("GOLDEN OM: no \(className) \(selector)")
        return nil
    }
    return found
}

private func wrapVoid(_ className: String, _ selector: String, _ name: String) {
    guard let m = method(className, selector) else { return }
    typealias Original = @convention(c) (AnyObject, Selector) -> Void
    let original = unsafeBitCast(method_getImplementation(m), to: Original.self)
    let sel = method_getName(m)
    let block: @convention(block) (AnyObject) -> Void = { this in note(name); original(this, sel) }
    method_setImplementation(m, imp_implementationWithBlock(block))
}

private func wrapError(_ className: String, _ selector: String, _ name: String) {
    guard let m = method(className, selector) else { return }
    typealias Original = @convention(c) (AnyObject, Selector, OpaquePointer?) -> Bool
    let original = unsafeBitCast(method_getImplementation(m), to: Original.self)
    let sel = method_getName(m)
    let block: @convention(block) (AnyObject, OpaquePointer?) -> Bool = { this, error in note(name); return original(this, sel, error) }
    method_setImplementation(m, imp_implementationWithBlock(block))
}

private func wrapObjectError(_ className: String, _ selector: String, _ name: String) {
    guard let m = method(className, selector) else { return }
    typealias Original = @convention(c) (AnyObject, Selector, AnyObject?, OpaquePointer?) -> Bool
    let original = unsafeBitCast(method_getImplementation(m), to: Original.self)
    let sel = method_getName(m)
    let block: @convention(block) (AnyObject, AnyObject?, OpaquePointer?) -> Bool = { this, object, error in
        note(name); return original(this, sel, object, error)
    }
    method_setImplementation(m, imp_implementationWithBlock(block))
}

private func wrapObstruction() {
    let selector = "addFriendlyObstruction:purpose:detailedReason:error:"
    guard let m = method("OMIDPrebidorgAdSession", selector) else { return }
    typealias Original = @convention(c) (AnyObject, Selector, AnyObject, Int, AnyObject?, OpaquePointer?) -> Bool
    let original = unsafeBitCast(method_getImplementation(m), to: Original.self)
    let sel = method_getName(m)
    let block: @convention(block) (AnyObject, AnyObject, Int, AnyObject?, OpaquePointer?) -> Bool = { this, view, purpose, reason, error in
        note("obstruction"); return original(this, sel, view, purpose, reason, error)
    }
    method_setImplementation(m, imp_implementationWithBlock(block))
}

private func wrapTwoFloats(_ className: String, _ selector: String, _ name: String) {
    guard let m = method(className, selector) else { return }
    typealias Original = @convention(c) (AnyObject, Selector, CGFloat, CGFloat) -> Void
    let original = unsafeBitCast(method_getImplementation(m), to: Original.self)
    let sel = method_getName(m)
    let block: @convention(block) (AnyObject, CGFloat, CGFloat) -> Void = { this, a, b in note(name); original(this, sel, a, b) }
    method_setImplementation(m, imp_implementationWithBlock(block))
}

private func wrapFloat(_ className: String, _ selector: String, _ name: String) {
    guard let m = method(className, selector) else { return }
    typealias Original = @convention(c) (AnyObject, Selector, CGFloat) -> Void
    let original = unsafeBitCast(method_getImplementation(m), to: Original.self)
    let sel = method_getName(m)
    let block: @convention(block) (AnyObject, CGFloat) -> Void = { this, a in note(name); original(this, sel, a) }
    method_setImplementation(m, imp_implementationWithBlock(block))
}

private func wrapInteger(_ className: String, _ selector: String, _ name: String) {
    guard let m = method(className, selector) else { return }
    typealias Original = @convention(c) (AnyObject, Selector, Int) -> Void
    let original = unsafeBitCast(method_getImplementation(m), to: Original.self)
    let sel = method_getName(m)
    let block: @convention(block) (AnyObject, Int) -> Void = { this, a in note(name); original(this, sel, a) }
    method_setImplementation(m, imp_implementationWithBlock(block))
}

/// Starts recording. Call once, before the SDK starts.
func recordOmCalls() {
    wrapVoid("OMIDPrebidorgAdSession", "start", "start")
    wrapVoid("OMIDPrebidorgAdSession", "finish", "finish")
    wrapObstruction()
    wrapError("OMIDPrebidorgAdEvents", "impressionOccurredWithError:", "impression")
    wrapError("OMIDPrebidorgAdEvents", "loadedWithError:", "loaded")
    wrapObjectError("OMIDPrebidorgAdEvents", "loadedWithVastProperties:error:", "videoLoaded")
    wrapTwoFloats("OMIDPrebidorgMediaEvents", "startWithDuration:mediaPlayerVolume:", "videoStarted")
    for event in ["firstQuartile", "midpoint", "thirdQuartile", "complete", "pause", "resume", "skipped"] {
        wrapVoid("OMIDPrebidorgMediaEvents", event, event)
    }
    wrapFloat("OMIDPrebidorgMediaEvents", "volumeChangeTo:", "volume")
    wrapInteger("OMIDPrebidorgMediaEvents", "playerStateChangeTo:", "playerState")
    wrapInteger("OMIDPrebidorgMediaEvents", "adUserInteractionWithType:", "click")
}
