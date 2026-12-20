// The native spelling of the OpenRTB constants (`Signals.Api.MRAID_2`, `Signals.Protocols.VAST_2_0`...), and, as in
// native iOS, `Signals.Protocols(11)` for any other value. (Native's integer literals, `api = [3, 5]`, need a
// `required` initializer, which an extension of a Kotlin class can't add.)

extension Signals.Api {
    @objc public static var VPAID_1: Signals.Api { Signals.Api(1) }
    @objc public static var VPAID_2: Signals.Api { Signals.Api(2) }
    @objc public static var MRAID_1: Signals.Api { Signals.Api(3) }
    @objc public static var ORMMA: Signals.Api { Signals.Api(4) }
    @objc public static var MRAID_2: Signals.Api { Signals.Api(5) }
    @objc public static var MRAID_3: Signals.Api { Signals.Api(6) }
    @objc public static var OMID_1: Signals.Api { Signals.Api(7) }
}
extension Signals.PlaybackMethod {
    @objc public static var AutoPlaySoundOn: Signals.PlaybackMethod { Signals.PlaybackMethod(1) }
    @objc public static var AutoPlaySoundOff: Signals.PlaybackMethod { Signals.PlaybackMethod(2) }
    @objc public static var ClickToPlay: Signals.PlaybackMethod { Signals.PlaybackMethod(3) }
    @objc public static var MouseOver: Signals.PlaybackMethod { Signals.PlaybackMethod(4) }
    @objc public static var EnterSoundOn: Signals.PlaybackMethod { Signals.PlaybackMethod(5) }
    @objc public static var EnterSoundOff: Signals.PlaybackMethod { Signals.PlaybackMethod(6) }
}
extension Signals.Protocols {
    @objc public static var VAST_1_0: Signals.Protocols { Signals.Protocols(1) }
    @objc public static var VAST_2_0: Signals.Protocols { Signals.Protocols(2) }
    @objc public static var VAST_3_0: Signals.Protocols { Signals.Protocols(3) }
    @objc public static var VAST_1_0_Wrapper: Signals.Protocols { Signals.Protocols(4) }
    @objc public static var VAST_2_0_Wrapper: Signals.Protocols { Signals.Protocols(5) }
    @objc public static var VAST_3_0_Wrapper: Signals.Protocols { Signals.Protocols(6) }
    @objc public static var VAST_4_0: Signals.Protocols { Signals.Protocols(7) }
    @objc public static var VAST_4_0_Wrapper: Signals.Protocols { Signals.Protocols(8) }
    @objc public static var DAAST_1_0: Signals.Protocols { Signals.Protocols(9) }
    @objc public static var DAAST_1_0_WRAPPER: Signals.Protocols { Signals.Protocols(10) }
}
extension Signals.Placement {
    @objc public static var InStream: Signals.Placement { Signals.Placement(1) }
    @objc public static var InBanner: Signals.Placement { Signals.Placement(2) }
    @objc public static var InArticle: Signals.Placement { Signals.Placement(3) }
    @objc public static var InFeed: Signals.Placement { Signals.Placement(4) }
    @objc public static var Interstitial: Signals.Placement { Signals.Placement(5) }
    @objc public static var Slider: Signals.Placement { Signals.Placement(5) }
    @objc public static var Floating: Signals.Placement { Signals.Placement(5) }

    @objc public static func getPlacementByRawValue(_ value: Int) -> Signals.Placement? {
        (1...5).contains(value) ? Signals.Placement(value) : nil
    }
}

public typealias Plcmnt = Signals.Plcmt

extension Signals.Plcmt {
    @objc public static var Instream: Signals.Plcmt { Signals.Plcmt(1) }
    @objc public static var AccompanyingContent: Signals.Plcmt { Signals.Plcmt(2) }
    @objc public static var Interstitial: Signals.Plcmt { Signals.Plcmt(3) }
    @objc public static var NoContent: Signals.Plcmt { Signals.Plcmt(4) }

    @objc public static func getPlacementByRawValue(_ value: Int) -> Signals.Plcmt? {
        (1...4).contains(value) ? Signals.Plcmt(value) : nil
    }
}

extension Signals.StartDelay {
    @objc public static var PreRoll: Signals.StartDelay { Signals.StartDelay(0) }
    @objc public static var GenericMidRoll: Signals.StartDelay { Signals.StartDelay(-1) }
    @objc public static var GenericPostRoll: Signals.StartDelay { Signals.StartDelay(-2) }
}
// Native iOS names several creative attributes the OpenRTB list groups (Shaky, Flashing... are all attribute 10).
extension Signals.CreativeAttribute {
    @objc public static var AudioAd_Autoplay: Signals.CreativeAttribute { Signals.CreativeAttribute(1) }
    @objc public static var AudioAd_UserInitiated: Signals.CreativeAttribute { Signals.CreativeAttribute(2) }
    @objc public static var Expandable_Automatic: Signals.CreativeAttribute { Signals.CreativeAttribute(3) }
    @objc public static var Expandable_Click: Signals.CreativeAttribute { Signals.CreativeAttribute(4) }
    @objc public static var Expandable_Rollover: Signals.CreativeAttribute { Signals.CreativeAttribute(5) }
    @objc public static var InBanner_Autoplay: Signals.CreativeAttribute { Signals.CreativeAttribute(6) }
    @objc public static var InBanner_UserInitiated: Signals.CreativeAttribute { Signals.CreativeAttribute(7) }
    @objc public static var Pop: Signals.CreativeAttribute { Signals.CreativeAttribute(8) }
    @objc public static var Provocative: Signals.CreativeAttribute { Signals.CreativeAttribute(9) }
    @objc public static var SuggestiveImagery: Signals.CreativeAttribute { Signals.CreativeAttribute(9) }
    @objc public static var Shaky: Signals.CreativeAttribute { Signals.CreativeAttribute(10) }
    @objc public static var Flashing: Signals.CreativeAttribute { Signals.CreativeAttribute(10) }
    @objc public static var Flickering: Signals.CreativeAttribute { Signals.CreativeAttribute(10) }
    @objc public static var ExtremeAnimation: Signals.CreativeAttribute { Signals.CreativeAttribute(10) }
    @objc public static var Smileys: Signals.CreativeAttribute { Signals.CreativeAttribute(10) }
    @objc public static var Surveys: Signals.CreativeAttribute { Signals.CreativeAttribute(11) }
    @objc public static var TextOnly: Signals.CreativeAttribute { Signals.CreativeAttribute(12) }
    @objc public static var UserInteractive: Signals.CreativeAttribute { Signals.CreativeAttribute(13) }
    @objc public static var WindowsDialog: Signals.CreativeAttribute { Signals.CreativeAttribute(14) }
    @objc public static var AlertStyle: Signals.CreativeAttribute { Signals.CreativeAttribute(14) }
    @objc public static var AudioButton: Signals.CreativeAttribute { Signals.CreativeAttribute(15) }
    @objc public static var SkipButton: Signals.CreativeAttribute { Signals.CreativeAttribute(16) }
    @objc public static var AdobeFlash: Signals.CreativeAttribute { Signals.CreativeAttribute(17) }
}
extension Signals.Api {
    @objc public convenience init(_ value: Int) { self.init(value: Int32(value)) }
}

extension Signals.PlaybackMethod {
    @objc public convenience init(_ value: Int) { self.init(value: Int32(value)) }
}

extension Signals.Protocols {
    @objc public convenience init(_ value: Int) { self.init(value: Int32(value)) }
}

extension Signals.Placement {
    @objc public convenience init(_ value: Int) { self.init(value: Int32(value)) }
}

extension Signals.Plcmt {
    @objc public convenience init(_ value: Int) { self.init(value: Int32(value)) }
}

extension Signals.StartDelay {
    @objc public convenience init(_ value: Int) { self.init(value: Int32(value)) }
}

extension Signals.CreativeAttribute {
    @objc public convenience init(_ value: Int) { self.init(value: Int32(value)) }
}
