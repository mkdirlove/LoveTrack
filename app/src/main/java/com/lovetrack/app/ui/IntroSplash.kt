package com.lovetrack.app.ui

import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.graphics.drawable.AnimatedImageDrawable
import android.graphics.drawable.Drawable
import android.os.Build
import android.widget.ImageView
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.lovetrack.app.R

/** How long the heartbeat shows before the app fades in: two full beats. */
const val INTRO_MS = 2400L

/**
 * Full-screen heartbeat shown right after the system splash.
 * The GIF plays on Android 9+ (animated decoding); older versions show its first frame.
 */
@Composable
fun IntroSplash() {
    Box(
        modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background),
        contentAlignment = Alignment.Center,
    ) {
        AndroidView(
            modifier = Modifier.size(220.dp),
            factory = { ctx ->
                ImageView(ctx).apply {
                    adjustViewBounds = true
                    val drawable: Drawable? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                        runCatching {
                            ImageDecoder.decodeDrawable(ImageDecoder.createSource(ctx.resources, R.raw.heartbeat))
                        }.getOrNull()
                    } else {
                        BitmapFactory.decodeResource(ctx.resources, R.raw.heartbeat)?.let {
                            android.graphics.drawable.BitmapDrawable(ctx.resources, it)
                        }
                    }
                    setImageDrawable(drawable)
                    (drawable as? AnimatedImageDrawable)?.start()
                }
            },
        )
    }
}
