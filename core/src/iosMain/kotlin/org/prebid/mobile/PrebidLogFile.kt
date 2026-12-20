package org.prebid.mobile

import kotlinx.cinterop.BetaInteropApi
import kotlinx.cinterop.ExperimentalForeignApi
import platform.Foundation.NSDate
import platform.Foundation.NSFileHandle
import platform.Foundation.NSFileManager
import platform.Foundation.NSISO8601DateFormatter
import platform.Foundation.NSString
import platform.Foundation.NSTemporaryDirectory
import platform.Foundation.NSUTF8StringEncoding
import platform.Foundation.closeFile
import platform.Foundation.create
import platform.Foundation.dataUsingEncoding
import platform.Foundation.fileHandleForWritingAtPath
import platform.Foundation.seekToEndOfFile
import platform.Foundation.stringWithContentsOfFile
import platform.Foundation.writeData
import platform.Foundation.writeToFile
import platform.darwin.dispatch_async
import platform.darwin.dispatch_queue_create
import platform.darwin.dispatch_sync

/**
 * iOS `Log.logToFile` (`Prebid.shared.debugLogFileEnabled`): the SDK's log lines are also appended to a file in the
 * app's temporary directory, read with [getLogFileAsString]. A `customLogger` receives the lines instead, as natively.
 */
public object PrebidLogFile {
    /** Whether log lines are written to the file. Off by default. */
    public var enabled: Boolean = false

    /** The file: `prebid-mobile-sdk.txt` in `NSTemporaryDirectory()`, as natively. */
    public val path: String get() = NSTemporaryDirectory().trimEnd('/') + "/prebid-mobile-sdk.txt"

    private val queue = dispatch_queue_create("prebid-mobile-sdk", null)
    private val dates = NSISO8601DateFormatter()

    /** The file's text; null when there is no file. */
    @OptIn(ExperimentalForeignApi::class)
    public fun getLogFileAsString(): String? {
        var text: String? = null
        dispatch_sync(queue) { text = NSString.stringWithContentsOfFile(path, NSUTF8StringEncoding, null) }
        return text
    }

    /** Empties the file. */
    @OptIn(ExperimentalForeignApi::class, BetaInteropApi::class)
    public fun clearLogFile() {
        dispatch_sync(queue) { NSString.create(string = "").writeToFile(path, true, NSUTF8StringEncoding, null) }
    }

    @OptIn(ExperimentalForeignApi::class, BetaInteropApi::class)
    internal fun write(line: String) {
        if (!enabled) return
        val data = NSString.create(string = "${dates.stringFromDate(NSDate())} $line\n").dataUsingEncoding(NSUTF8StringEncoding)
            ?: return
        dispatch_async(queue) {
            val file = path
            if (!NSFileManager.defaultManager.fileExistsAtPath(file)) {
                data.writeToFile(file, true)
            } else {
                NSFileHandle.fileHandleForWritingAtPath(file)?.let {
                    it.seekToEndOfFile()
                    it.writeData(data)
                    it.closeFile()
                }
            }
        }
    }
}
