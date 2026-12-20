@file:OptIn(ExperimentalForeignApi::class)

package org.prebid.mobile.internal.rendering

import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.cValue
import org.prebid.mobile.internal.IosViewInspector
import org.prebid.mobile.internal.PrebidLog
import platform.EventKit.EKAlarm
import platform.EventKit.EKEvent
import platform.EventKit.EKEventStore
import platform.EventKit.EKRecurrenceDayOfWeek
import platform.EventKit.EKRecurrenceEnd
import platform.EventKit.EKRecurrenceFrequency
import platform.EventKit.EKRecurrenceRule
import platform.EventKitUI.EKEventEditViewAction
import platform.EventKitUI.EKEventEditViewController
import platform.EventKitUI.EKEventEditViewDelegateProtocol
import platform.Foundation.NSBundle
import platform.Foundation.NSData
import platform.Foundation.NSDate
import platform.Foundation.NSHTTPURLResponse
import platform.Foundation.NSNumber
import platform.Foundation.NSOperatingSystemVersion
import platform.Foundation.NSProcessInfo
import platform.Foundation.NSTimeZone
import platform.Foundation.NSURL
import platform.Foundation.NSURLSession
import platform.Foundation.dataTaskWithURL
import platform.Foundation.dateWithTimeIntervalSince1970
import platform.Foundation.localTimeZone
import platform.Foundation.timeIntervalSince1970
import platform.Photos.PHAccessLevelAddOnly
import platform.Photos.PHAssetCreationRequest
import platform.Photos.PHAssetResourceTypePhoto
import platform.Photos.PHAuthorizationStatusAuthorized
import platform.Photos.PHAuthorizationStatusLimited
import platform.Photos.PHPhotoLibrary
import platform.UIKit.UIAlertAction
import platform.UIKit.UIAlertActionStyleCancel
import platform.UIKit.UIAlertActionStyleDefault
import platform.UIKit.UIAlertController
import platform.UIKit.UIAlertControllerStyleAlert
import platform.UIKit.UIImage
import platform.darwin.NSObject
import platform.darwin.dispatch_async
import platform.darwin.dispatch_get_main_queue

/**
 * MRAID `createCalendarEvent` and `storePicture` on iOS, which the native iOS SDK doesn't support: the system's
 * screen to add an event (iOS 17 and later, which shows it without calendar access), and the photo library when
 * the app declares `NSPhotoLibraryAddUsageDescription`.
 */
internal object IosMraidDevice {
    private const val MAX_PICTURE_BYTES = 20 * 1024 * 1024
    private val openEditors = mutableSetOf<EditorDelegate>()

    fun canCreateCalendarEvents(): Boolean =
        NSProcessInfo.processInfo.isOperatingSystemAtLeastVersion(cValue<NSOperatingSystemVersion> { majorVersion = 17 })

    fun canStorePictures(): Boolean =
        NSBundle.mainBundle.objectForInfoDictionaryKey("NSPhotoLibraryAddUsageDescription") != null

    fun createCalendarEvent(event: MraidCalendarEvent): Boolean {
        if (!canCreateCalendarEvents()) return false
        val presenter = IosViewInspector.topViewController() ?: return false
        val resolved = event.resolve(nowMillis()) { utc ->
            (NSTimeZone.localTimeZone.secondsFromGMTForDate(date(utc)) * 1000L).toInt()
        }
        val store = EKEventStore()
        val ekEvent = EKEvent.eventWithEventStore(store).apply {
            title = resolved.title
            notes = resolved.notes.takeIf { it.isNotEmpty() }
            location = resolved.location.takeIf { it.isNotEmpty() }
            startDate = date(resolved.startMillis)
            endDate = date(resolved.endMillis)
            setAllDay(false)
            resolved.recurrence?.let { recurrenceRule(it, resolved.untilMillis)?.let(::addRecurrenceRule) }
            resolved.alarmOffsetMillis?.let { addAlarm(EKAlarm.alarmWithRelativeOffset(it / 1000.0)) }
        }
        val editor = EKEventEditViewController()
        editor.eventStore = store
        editor.event = ekEvent
        // The controller holds its delegate weakly: kept here until the user is done.
        val delegate = EditorDelegate { openEditors.remove(it) }
        openEditors += delegate
        editor.editViewDelegate = delegate
        presenter.presentViewController(editor, animated = true, completion = null)
        return true
    }

    private class EditorDelegate(private val onDone: (EditorDelegate) -> Unit) : NSObject(), EKEventEditViewDelegateProtocol {
        override fun eventEditViewController(controller: EKEventEditViewController, didCompleteWithAction: EKEventEditViewAction) {
            controller.dismissViewControllerAnimated(true, completion = null)
            onDone(this)
        }
    }

    private fun recurrenceRule(r: MraidRecurrence, untilMillis: Long?): EKRecurrenceRule? {
        val frequency: EKRecurrenceFrequency = when (r.frequency) {
            "daily" -> EKRecurrenceFrequency.EKRecurrenceFrequencyDaily
            "weekly" -> EKRecurrenceFrequency.EKRecurrenceFrequencyWeekly
            "monthly" -> EKRecurrenceFrequency.EKRecurrenceFrequencyMonthly
            "yearly" -> EKRecurrenceFrequency.EKRecurrenceFrequencyYearly
            else -> return null
        }
        // EventKit counts weekdays from 1 (Sunday); MRAID from 0.
        val weeks = r.weeksInMonth.takeIf { r.frequency == "monthly" }.orEmpty()
        val days = if (weeks.isEmpty()) r.daysInWeek.map { EKRecurrenceDayOfWeek.dayOfWeek(it.toLong() + 1) }
            else weeks.flatMap { w -> r.daysInWeek.map { EKRecurrenceDayOfWeek.dayOfWeek(it.toLong() + 1, w.toLong()) } }
        fun numbers(values: List<Int>) = values.takeIf { it.isNotEmpty() }?.map { NSNumber(int = it) }
        return EKRecurrenceRule(
            recurrenceWithFrequency = frequency,
            interval = (r.interval ?: 1).toLong(),
            daysOfTheWeek = days.takeIf { it.isNotEmpty() },
            daysOfTheMonth = numbers(r.daysInMonth),
            monthsOfTheYear = numbers(r.monthsInYear),
            weeksOfTheYear = null,
            daysOfTheYear = numbers(r.daysInYear),
            setPositions = null,
            end = untilMillis?.let { EKRecurrenceEnd.recurrenceEndWithEndDate(date(it)) },
        )
    }

    /**
     * As Android: the user is asked "Save image?", then the picture goes to the photo library, once the user lets
     * the app add photos. A refusal is an MRAID error, as MRAID asks. [onFailed] runs on the main thread.
     */
    fun storePicture(url: String, onFailed: (String) -> Unit): Boolean {
        if (!canStorePictures()) return false
        val nsUrl = NSURL.URLWithString(url) ?: return false
        val presenter = IosViewInspector.topViewController() ?: return false
        val alert = UIAlertController.alertControllerWithTitle(
            "Save image?", "Would you like to save this image? $url", UIAlertControllerStyleAlert,
        )
        alert.addAction(UIAlertAction.actionWithTitle("Cancel", UIAlertActionStyleCancel) { _ -> onFailed("The user did not save the picture") })
        alert.addAction(UIAlertAction.actionWithTitle("Save", UIAlertActionStyleDefault) { _ -> download(nsUrl, onFailed) })
        presenter.presentViewController(alert, animated = true, completion = null)
        return true
    }

    private fun download(url: NSURL, onFailed: (String) -> Unit) {
        fun fail(reason: String) {
            PrebidLog.error("MRAID", "storePicture: $reason")
            dispatch_async(dispatch_get_main_queue()) { onFailed("Failed to store picture") }
        }
        NSURLSession.sharedSession.dataTaskWithURL(url) { data, response, error ->
            val status = (response as? NSHTTPURLResponse)?.statusCode ?: 0
            when {
                error != null -> fail(error.localizedDescription)
                status !in 200L..299L -> fail("HTTP $status")
                data == null || data.length.toLong() == 0L || data.length.toLong() > MAX_PICTURE_BYTES -> fail("${data?.length ?: 0} bytes")
                UIImage.imageWithData(data) == null -> fail("not a picture")
                else -> save(data, ::fail)
            }
        }.resume()
    }

    private fun save(data: NSData, fail: (String) -> Unit) {
        PHPhotoLibrary.requestAuthorizationForAccessLevel(PHAccessLevelAddOnly) { status ->
            if (status != PHAuthorizationStatusAuthorized && status != PHAuthorizationStatusLimited) {
                return@requestAuthorizationForAccessLevel fail("no permission to add photos")
            }
            PHPhotoLibrary.sharedPhotoLibrary().performChanges({
                PHAssetCreationRequest.creationRequestForAsset().addResourceWithType(PHAssetResourceTypePhoto, data, null)
            }) { saved, error -> if (!saved) fail(error?.localizedDescription ?: "not saved") }
        }
    }

    private fun date(epochMillis: Long): NSDate = NSDate.dateWithTimeIntervalSince1970(epochMillis / 1000.0)

    private fun nowMillis(): Long = (NSDate().timeIntervalSince1970 * 1000).toLong()
}
