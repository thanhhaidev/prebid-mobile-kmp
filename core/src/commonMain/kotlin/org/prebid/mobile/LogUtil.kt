@file:OptIn(ExperimentalObjCName::class)

package org.prebid.mobile

import kotlin.experimental.ExperimentalObjCName
import kotlin.jvm.JvmStatic
import kotlin.native.ObjCName
import org.prebid.mobile.internal.PrebidLog

/**
 * The SDK's log, with the API of Android `LogUtil`: levels as `android.util.Log` priorities. It writes through
 * [PrebidMobile.logLevel] and [PrebidMobile.customLogger], so both APIs see the same lines.
 */
public object LogUtil {
    public const val NONE: Int = -1
    public const val VERBOSE: Int = 2
    // Xcode defines the macro DEBUG in Debug builds, so the Objective-C header can't have a member of that name.
    @ObjCName("LEVEL_DEBUG", swiftName = "DEBUG")
    public const val DEBUG: Int = 3
    public const val INFO: Int = 4
    public const val WARN: Int = 5
    public const val ERROR: Int = 6
    public const val ASSERT: Int = 7

    private const val DEFAULT_TAG = "PrebidMobile"

    /** Receives log lines (Android `LogUtil.PrebidLogger`). */
    public interface PrebidLogger {
        public fun println(messagePriority: Int, tag: String, message: String)
        public fun e(tag: String, message: String, throwable: Throwable?)
    }

    @JvmStatic
    public fun setLogLevel(level: Int) { PrebidMobile.logLevel = toLevel(level) }

    @JvmStatic
    public fun getLogLevel(): Int = PrebidMobile.logLevel.let { if (it == LogLevel.NONE) NONE else it.priority }

    @JvmStatic
    public fun setLogger(newLogger: PrebidLogger) {
        PrebidMobile.customLogger = org.prebid.mobile.PrebidLogger { level, tag, message ->
            newLogger.println(level.priority, tag, message)
        }
    }

    @JvmStatic public fun verbose(message: String) { verbose(DEFAULT_TAG, message) }
    @JvmStatic public fun debug(message: String) { debug(DEFAULT_TAG, message) }
    @JvmStatic public fun info(message: String) { info(DEFAULT_TAG, message) }
    @JvmStatic public fun warning(message: String) { warning(DEFAULT_TAG, message) }
    @JvmStatic public fun error(message: String) { error(DEFAULT_TAG, message) }

    @JvmStatic public fun verbose(tag: String, msg: String) { PrebidLog.log(LogLevel.VERBOSE, tag, msg) }
    @JvmStatic public fun debug(tag: String, msg: String) { PrebidLog.log(LogLevel.DEBUG, tag, msg) }
    @JvmStatic public fun info(tag: String, msg: String) { PrebidLog.log(LogLevel.INFO, tag, msg) }
    @JvmStatic public fun warning(tag: String, msg: String) { PrebidLog.log(LogLevel.WARN, tag, msg) }
    @JvmStatic public fun error(tag: String, msg: String) { PrebidLog.log(LogLevel.ERROR, tag, msg) }
    @JvmStatic public fun wtf(tag: String, msg: String) { PrebidLog.log(LogLevel.ERROR, tag, msg) }

    @JvmStatic
    public fun error(tag: String, message: String, throwable: Throwable?) {
        PrebidLog.log(LogLevel.ERROR, tag, if (throwable == null) message else "$message: $throwable")
    }

    /** Logs [message] at [messagePriority] (a `VERBOSE`… `ASSERT` constant). */
    @JvmStatic
    public fun print(messagePriority: Int, message: String) {
        PrebidLog.log(toLevel(messagePriority).takeIf { it != LogLevel.NONE } ?: return, DEFAULT_TAG, message)
    }

    private fun toLevel(priority: Int): LogLevel = when {
        priority < VERBOSE -> LogLevel.NONE
        priority >= ERROR -> LogLevel.ERROR
        else -> LogLevel.entries.first { it.priority == priority }
    }
}

/** A Prebid Server host (Android `Host`): only [CUSTOM] remains, with the URL the app gives it. */
@kotlin.native.ObjCName("Host", exact = true)
public enum class Host {
    CUSTOM;

    /** The auction URL. */
    public var hostUrl: String = ""

    public companion object {
        /** [CUSTOM] with [url]. */
        @JvmStatic
        public fun createCustomHost(url: String): Host = CUSTOM.also { it.hostUrl = url }
    }
}
