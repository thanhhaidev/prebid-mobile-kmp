package org.prebid.kmp.docsnippets

import android.os.Bundle
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

// What the docs' examples take from the app or from libraries the SDK doesn't depend on: a material design library's
// `Text` and `Button`, an image loader's `AsyncImage`, an analytics tool. Only their shape matters here.

@Composable
fun Text(text: String, modifier: Modifier = Modifier) = BasicText(text, modifier)

@Composable
fun Button(onClick: () -> Unit, enabled: Boolean = true, content: @Composable () -> Unit) = Box { content() }

@Composable
fun AsyncImage(model: String?, contentDescription: String?, modifier: Modifier = Modifier) = Box(modifier)

object Firebase {
    val analytics = Analytics()

    class Analytics {
        fun logEvent(name: String, params: Bundle) {}
    }
}
