package com.example.nflsimtext.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.example.nflsimtext.ui.components.SecondaryButton
import com.example.nflsimtext.ui.components.SituationBlock
import com.example.nflsimtext.ui.theme.NdTheme
import com.example.nflsimtext.ui.theme.ThemeSetting
import com.example.nflsimtext.ui.theme.next

/**
 * Everything about the app rather than the club: how it looks and feels, the
 * saves, the tuning table and the way back to the title screen. They used to
 * share the hub's one row of links with the GM's work.
 */
@Composable
fun SettingsScreen(
    theme: ThemeSetting,
    onTheme: (ThemeSetting) -> Unit,
    haptics: Boolean,
    onHaptics: (Boolean) -> Unit,
    editPlayers: Boolean,
    onEditPlayers: (Boolean) -> Unit,
    onNavigate: (Tab) -> Unit,
    onTitle: () -> Unit,
    onBack: () -> Unit,
) {
    val c = NdTheme.colors
    val wide = Modifier.fillMaxWidth().padding(top = NdTheme.spacing.s)
    ScreenList {
        item { Text("Settings", style = NdTheme.type.display, color = c.chalk) }
        item {
            SituationBlock("Look and feel") {
                SecondaryButton("Theme: ${theme.label}", { onTheme(theme.next()) }, Modifier.fillMaxWidth())
                SecondaryButton(if (haptics) "Haptics: on" else "Haptics: off", { onHaptics(!haptics) }, wide)
                // The crowd at a called or replayed game; a tap plays a cheer at the new level.
                val context = androidx.compose.ui.platform.LocalContext.current
                val crowd = rememberCrowd()
                SecondaryButton("Crowd sound: ${com.example.nflsimtext.audio.CrowdSound.volume.label}", {
                    com.example.nflsimtext.audio.CrowdSound.set(context.applicationContext, com.example.nflsimtext.audio.CrowdSound.volume.next())
                    crowd.play(com.nflsim.engine.narrative.CrowdReaction(com.nflsim.engine.narrative.CrowdCue.CHEER, 0.8f))
                }, wide)
                // Draft night read aloud by the phone's own voice; quiet with the crowd off too.
                androidx.compose.runtime.remember { com.example.nflsimtext.audio.CommentaryVoice.load(context.applicationContext); 0 }
                SecondaryButton(
                    if (com.example.nflsimtext.audio.CommentaryVoice.on) "Draft commentary voice: on" else "Draft commentary voice: off",
                    { com.example.nflsimtext.audio.CommentaryVoice.set(context.applicationContext, !com.example.nflsimtext.audio.CommentaryVoice.on) },
                    wide,
                )
            }
        }
        item {
            SituationBlock("Your dynasty") {
                SecondaryButton("Saves", { onNavigate(Tab.SAVES) }, Modifier.fillMaxWidth())
                SecondaryButton("Glossary", { onNavigate(Tab.GLOSSARY) }, wide)
                SecondaryButton(if (editPlayers) "Player editing: on" else "Player editing: off",
                    { onEditPlayers(!editPlayers) }, wide)
                if (editPlayers) SecondaryButton("Edit players", { onNavigate(Tab.EDIT_FIND) }, wide)
                Text(
                    "With editing on, you can rewrite any player's position, ratings and hidden traits.",
                    style = NdTheme.type.caption, color = c.chalkDim, modifier = Modifier.padding(top = NdTheme.spacing.xs),
                )
                SecondaryButton("About Fourth & Forever", { onNavigate(Tab.ABOUT) }, wide)
                SecondaryButton("Back to the title screen", onTitle, wide)
            }
        }
        item {
            SituationBlock("Under the hood") {
                Column {
                    Text(
                        "Every number the simulation plays by, and presets for a different league.",
                        style = NdTheme.type.caption, color = c.chalkDim,
                    )
                    SecondaryButton("Tuning", { onNavigate(Tab.TUNING) }, wide)
                    SecondaryButton("Design gallery", { onNavigate(Tab.GALLERY) }, wide)
                }
            }
        }
        item { SecondaryButton("Back to the hub", onBack, Modifier.fillMaxWidth()) }
    }
}
