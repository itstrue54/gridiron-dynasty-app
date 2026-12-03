package com.example.nflsimtext.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import com.example.nflsimtext.audio.CommentaryVoice
import com.example.nflsimtext.audio.DraftVoice
import com.example.nflsimtext.ui.components.Chip
import com.example.nflsimtext.ui.components.SecondaryButton
import com.example.nflsimtext.ui.components.Situation
import com.example.nflsimtext.ui.components.SituationBlock
import com.example.nflsimtext.ui.components.StatusTag
import com.example.nflsimtext.ui.components.TagTone
import com.example.nflsimtext.ui.theme.NdTheme
import com.nflsim.engine.narrative.CrowdCue
import com.nflsim.engine.narrative.CrowdReaction
import com.nflsim.engine.narrative.DraftCommentary

/**
 * Draft night's pacing (SPEC 8.5): which picks are read aloud and how long
 * each holds the stage. The first round is the show - every pick announced
 * and argued over; the next two are announced, with the analyst only for a
 * steal or a howler; after that the picks come quickly and only the user's
 * own, and the very best and worst, are read. The user's pick always gets
 * the full treatment.
 */
internal object DraftShow {

    /** Whether the podium reads this pick out. */
    fun announces(round: Int, mine: Boolean, mood: DraftCommentary.Mood): Boolean =
        mine || round <= 3 || notable(mood)

    /** Whether the analyst has his say out loud. */
    fun argues(round: Int, mine: Boolean, mood: DraftCommentary.Mood): Boolean =
        mine || round == 1 || (round <= 3 && notable(mood))

    /** How long a pick's name holds before the room reacts, when nobody is reading it out. */
    fun beforeCrowdMs(round: Int, mine: Boolean): Long = when {
        mine || round == 1 -> 1_100L
        round <= 3 -> 650L
        else -> 250L
    }

    /** How long a pick holds the stage after the room has reacted. */
    fun holdMs(round: Int, mine: Boolean, spoken: Boolean): Long = when {
        mine -> 2_200L
        round == 1 -> if (spoken) 700L else 2_400L
        round <= 3 -> if (spoken) 450L else 1_100L
        else -> 350L
    }

    private fun notable(mood: DraftCommentary.Mood) =
        mood == DraftCommentary.Mood.LOVE || mood == DraftCommentary.Mood.HATE

    /** What the room did, in words, for the screen and for anyone not listening. */
    fun crowdLine(reaction: CrowdReaction?): String = when (reaction?.cue) {
        CrowdCue.ROAR -> "The room erupts."
        CrowdCue.CHEER -> if (reaction.level >= 0.8f) "Big cheers." else "Applause."
        CrowdCue.BOO -> if (reaction.level >= 0.9f) "Loud boos." else "Scattered boos."
        CrowdCue.GROAN -> "A groan from the room."
        CrowdCue.MURMUR -> "A murmur."
        CrowdCue.GASP -> "A gasp."
        else -> "Polite applause."
    }

    /** A grade's colour: an A is good news, a D or F is not. */
    fun tone(letter: String?): TagTone = when (letter?.firstOrNull()) {
        'A' -> TagTone.INFO
        'D', 'F' -> TagTone.URGENT
        'C' -> TagTone.CAUTION
        else -> TagTone.NEUTRAL
    }
}

/** The commentator for draft night, let go when the screen is. */
@Composable
internal fun rememberDraftVoice(): DraftVoice {
    val context = LocalContext.current
    remember { CommentaryVoice.load(context.applicationContext); 0 }
    val voice = remember { DraftVoice(context.applicationContext) }
    DisposableEffect(voice) { onDispose { voice.shutdown() } }
    return voice
}

/** A pick on the stage: what draft night shows while it reads one out. */
internal data class StagePick(
    val call: DraftCommentary.Call,
    val club: String,
    val abbrev: String,
    val player: String,
    val detail: String,
    val grade: String?,
    val mine: Boolean,
    /** Whether the room has reacted and the analyst had his say. */
    val judged: Boolean,
)

/**
 * The podium: the pick being read, then the analyst's take and the room's
 * reaction. A screen reader hears each change as it happens.
 */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
internal fun DraftStage(
    stage: StagePick?,
    live: Boolean,
    toGo: Int,
    onTheClock: String?,
    onSkip: () -> Unit,
) {
    val c = NdTheme.colors
    val title = when {
        stage != null -> "Round ${stage.call.round} · Pick ${stage.call.overallPick}"
        onTheClock != null -> "On the clock"
        else -> "Draft night"
    }
    SituationBlock(
        title,
        situation = when {
            stage?.mine == true -> Situation.THIRD_DOWN
            stage == null && onTheClock != null -> Situation.TWO_MINUTE
            else -> Situation.NORMAL
        },
        meta = if (live && toGo > 0) "$toGo to your pick" else null,
    ) {
        // The controls first, so they stay put while each pick's lines come and go beneath them.
        FlowRow(
            Modifier.padding(bottom = NdTheme.spacing.s),
            horizontalArrangement = Arrangement.spacedBy(NdTheme.spacing.s),
            verticalArrangement = Arrangement.spacedBy(NdTheme.spacing.s),
        ) {
            if (live && toGo > 0) SecondaryButton("Skip to my pick", onSkip)
            else if (live) SecondaryButton("Skip ahead", onSkip)
            val context = LocalContext.current
            Chip(if (CommentaryVoice.on) "Voice on" else "Voice off", CommentaryVoice.on,
                role = androidx.compose.ui.semantics.Role.Switch) {
                CommentaryVoice.set(context.applicationContext, !CommentaryVoice.on)
            }
        }
        Column(Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite }) {
            if (stage == null) {
                Text(onTheClock ?: "The draft is done.", style = NdTheme.type.title, color = c.chalk)
            } else {
                Text(
                    "${stage.club.uppercase()} SELECT" + if (stage.mine) " (YOU)" else "",
                    style = NdTheme.type.label, color = if (stage.mine) c.pylonText else c.chalkDim,
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(stage.player, style = NdTheme.type.headline, color = c.chalk, modifier = Modifier.weight(1f))
                    if (stage.judged) stage.grade?.let { StatusTag(it, DraftShow.tone(it)) }
                }
                Text(stage.detail, style = NdTheme.type.caption, color = c.chalkDim)
                if (stage.judged) {
                    Text(
                        "“${stage.call.verdict}”",
                        style = NdTheme.type.body, color = c.chalk,
                        modifier = Modifier.padding(top = NdTheme.spacing.s),
                    )
                    Text("— ${DraftCommentary.analyst}, draft analyst", style = NdTheme.type.caption, color = c.chalkDim)
                    Text(
                        DraftShow.crowdLine(stage.call.crowd),
                        style = NdTheme.type.label, color = c.chalkDim,
                        modifier = Modifier.padding(top = NdTheme.spacing.xs),
                    )
                }
            }
        }
    }
}
