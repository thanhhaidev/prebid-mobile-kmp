package org.prebid.kmp.composedemo

import android.graphics.BitmapFactory
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import java.net.URL

internal actual fun loadImage(url: String): ImageBitmap? {
    val bytes = URL(url).openStream().use { it.readBytes() }
    return BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
}
