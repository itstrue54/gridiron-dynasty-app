package com.example.nflsimtext.ui

import android.content.Context
import android.content.ContextWrapper
import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.example.nflsimtext.audio.CrowdAudio
import com.example.nflsimtext.audio.CrowdSound

/**
 * The crowd for a screen (SPEC 10): loaded with the player's setting, and
 * hushed when the screen leaves or the app goes to the background, so it
 * never plays on past the game it is for.
 */
@Composable
internal fun rememberCrowd(): CrowdAudio {
    val context = LocalContext.current
    val crowd = remember { CrowdAudio.get(context.applicationContext) }
    remember { CrowdSound.load(context.applicationContext); 0 }
    val owner = remember(context) { context.findActivity() }
    DisposableEffect(owner) {
        val watch = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_STOP) crowd.hush() }
        owner?.lifecycle?.addObserver(watch)
        onDispose { owner?.lifecycle?.removeObserver(watch); crowd.hush() }
    }
    return crowd
}

private fun Context.findActivity(): ComponentActivity? {
    var c: Context? = this
    while (c is ContextWrapper) { if (c is ComponentActivity) return c; c = c.baseContext }
    return null
}
