package org.prebid.mobile.internal.video

/** What `AVPlayer` plays, as listed by the iOS SDK. */
internal actual val SUPPORTED_VIDEO_MIME_TYPES: List<String> =
    listOf("video/mp4", "video/quicktime", "video/x-m4v", "video/3gpp", "video/3gpp2")
