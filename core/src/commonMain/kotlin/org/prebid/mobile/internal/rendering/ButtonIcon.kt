package org.prebid.mobile.internal.rendering

import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi

/**
 * The images of the SDK's full-screen and video buttons, as the native SDKs draw them: PNGs from prebid-mobile-ios
 * (`PrebidImagesRepository.swift`, Apache License 2.0, Copyright Prebid.org, Inc.). The close button is also
 * prebid-mobile-android's `prebid_ic_close_interstitial`. Both platforms draw these bytes.
 */
internal enum class ButtonIcon(private val base64: String) {
    /** ✕ in a dark gray circle with a white ring, 114 px. */
    CLOSE(
        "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" +
        "lO2C000dAQAAAABJRU5ErkJggg==",
    ),

    /** ⏭ in a gray circle, 56 px: skips a video to its end card. */
    SKIP(
        "iVBORw0KGgoAAAANSUhEUgAAADgAAAA4CAYAAACohjseAAAAGXRFWHRTb2Z0d2FyZQBBZG9iZSBJbWFnZVJlYWR5ccllPAAAA3Np" +
        "VFh0WE1MOmNvbS5hZG9iZS54bXAAAAAAADw/eHBhY2tldCBiZWdpbj0i77u/IiBpZD0iVzVNME1wQ2VoaUh6cmVTek5UY3prYzlk" +
        "Ij8+IDx4OnhtcG1ldGEgeG1sbnM6eD0iYWRvYmU6bnM6bWV0YS8iIHg6eG1wdGs9IkFkb2JlIFhNUCBDb3JlIDUuNS1jMDE0IDc5" +
        "LjE1MTQ4MSwgMjAxMy8wMy8xMy0xMjowOToxNSAgICAgICAgIj4gPHJkZjpSREYgeG1sbnM6cmRmPSJodHRwOi8vd3d3LnczLm9y" +
        "Zy8xOTk5LzAyLzIyLXJkZi1zeW50YXgtbnMjIj4gPHJkZjpEZXNjcmlwdGlvbiByZGY6YWJvdXQ9IiIgeG1sbnM6eG1wTU09Imh0" +
        "dHA6Ly9ucy5hZG9iZS5jb20veGFwLzEuMC9tbS8iIHhtbG5zOnN0UmVmPSJodHRwOi8vbnMuYWRvYmUuY29tL3hhcC8xLjAvc1R5" +
        "cGUvUmVzb3VyY2VSZWYjIiB4bWxuczp4bXA9Imh0dHA6Ly9ucy5hZG9iZS5jb20veGFwLzEuMC8iIHhtcE1NOk9yaWdpbmFsRG9j" +
        "dW1lbnRJRD0ieG1wLmRpZDowMjU1YzhmYy00Y2JiLTQzMmEtYjhiNC1kZDc0ZWY1ZGI2ZmMiIHhtcE1NOkRvY3VtZW50SUQ9Inht" +
        "cC5kaWQ6REYyQzQxQzU3MTIzMTFFMzkxRTdGMDE5OUVDNzQzNjgiIHhtcE1NOkluc3RhbmNlSUQ9InhtcC5paWQ6REYyQzQxQzQ3" +
        "MTIzMTFFMzkxRTdGMDE5OUVDNzQzNjgiIHhtcDpDcmVhdG9yVG9vbD0iQWRvYmUgUGhvdG9zaG9wIENDIChNYWNpbnRvc2gpIj4g" +
        "PHhtcE1NOkRlcml2ZWRGcm9tIHN0UmVmOmluc3RhbmNlSUQ9InhtcC5paWQ6ZjQ3M2JjZmItZmZiNC00ODNkLTgxNjUtMzQzY2Jj" +
        "NWVkNGNiIiBzdFJlZjpkb2N1bWVudElEPSJ4bXAuZGlkOjAyNTVjOGZjLTRjYmItNDMyYS1iOGI0LWRkNzRlZjVkYjZmYyIvPiA8" +
        "L3JkZjpEZXNjcmlwdGlvbj4gPC9yZGY6UkRGPiA8L3g6eG1wbWV0YT4gPD94cGFja2V0IGVuZD0iciI/PgSl/0AAAAQDSURBVHja" +
        "3FpLTxNRFL4z00IBpS2kFozxgYnGRNMEXBDCwg3pX3DRNAQ2mLjUjexIXbnSxJ1JFz664wc0ZePOKNJoYkJii6IjErD0ARScMvVc" +
        "uBPHcdqZTnvvTHuSL4HOdO58Oa/v3h6EOtw4is8WAD0AD8ANcAF4cu0IIAF+Aw4Iqu1A8BTAB+gn5MyaDNgDFAA7hLhjCGLPBACD" +
        "gO4WvVcRsAXI20kQh+AQISdQCvMyYIN4lSnBAcA5klssrARYJ7lKlSD21AWA34aCiPP0G2C70Rc2a7gaXiWFxK6K7yN5Xmg1wT7A" +
        "FUCXA1pbL3mfvJnWIjRATkDOsW7SinJGJAUTYek0cop1kV6bt0pQIDnXhZxrHqKOilYIXrKxoDSqnvYBh3oX+Tp9zo/axy4SRWWK" +
        "oECaeDsZJnfWLMFhhgqllRbQE/hagm5yo2UbHR3ttZHkkBHBQJ28NLRsNnt/eXn5dT6ffzYzM3PGUGCWSi+q1eo7LfDnFl/Br93R" +
        "cJq/bzQTnrIsv+E47rgyVyqVnUQi8SAajb6tdT8mU1OXcdxNi6/xEyDqefB0s7mnkDvOepfLH4lEnqbT6Wm3280xDNOBWiHqa7k6" +
        "5jg+FArdFUXx0cTERB9DhdOnR7CfWnkLBG4tLS09X1hYuMyIZL+WoKuFxw36msrjOT8/Px9PJpNhBgT/8yCT0s7zfO/U1NTDTCZz" +
        "LxgMuigu1aNWAIpoZWYjIyO3V1dXr1HOQ+w8mVc1eKbm9XpDDIrNPznYaeZSE+Q7kCCvJlZFHWoKQbkDuclqgkcdSLCiJiixXr1c" +
        "Ln+hvMRvNcEDluQ2NzdTk5OTUcrkZHV72GdBDLZHRysrK0/Gx8dfSZJEs7CVtUUGx+shTXJA6Fc8Hr8zNjb2kjI5bHt6u4kirdUK" +
        "hUIadviR2dnZ94yyoIh0FEy+2fOYGscYCdgLPoa8qzAiJ6k9qCZYIheb0aWyEhWyLO+nUqlYOBxOMi7QuVo7epwX2808GVdH0gLW" +
        "YrHYtBE5CN0Pep+XSqWPVusYOvnp+++pguYG7L3rVrUpPnuZm5sbXlxc3BJFkXlvJd5bq0cQGz7VDrapevmkbhG1dhEbdiibFtiW" +
        "llwtgliXfm9D3flD74JQRwn0oMaGeey0rJ73jDa6X2mrm1ZJW1RnKEEwKLm4N/odvOPH4mS93g2CidjeRSfH4ZzDyGG1kkFNDiEo" +
        "0gd70ucgT2Kt+dnMSYTZ6QmJxLkX2X8ClyNFxdSOpJHxkAp5uAcxPihW6VzcvsRGvmQ1rwaJ4mHlzV1S1akP42m9P4ya/FXYwA5J" +
        "A89ZfYCTB2K3kcl5NNoE1aaMNHsbzFNHjzTXC2FlKN1F/hfImsyG0jve/ggwAGUmIpQGlnUKAAAAAElFTkSuQmCC",
    ),

    /** A white speaker, crossed out: the video is muted. 108 px. */
    MUTED(
        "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" +
        "QmCC",
    ),

    /** A white speaker: the video plays sound. 108 px. */
    SOUND_ON(
        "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",
    ),
    ;

    /** The PNG file. */
    @OptIn(ExperimentalEncodingApi::class)
    val png: ByteArray by lazy { Base64.decode(base64) }
}
