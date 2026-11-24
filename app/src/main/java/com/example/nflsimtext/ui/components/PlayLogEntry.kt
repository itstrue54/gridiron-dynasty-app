package com.example.nflsimtext.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.example.nflsimtext.ui.theme.NdTheme

/** What happened on the play, where it earns a coloured edge. */
enum class PlayEvent { SCORE, TURNOVER, FIRST_DOWN, PENALTY }

/** One line of the play log: down and distance in a fixed column, then the call. */
@Composable
fun PlayLogEntry(
    downDistance: String,
    text: String,
    modifier: Modifier = Modifier,
    event: PlayEvent? = null,
) {
    val c = NdTheme.colors
    val edge: Color = when (event) {
        PlayEvent.SCORE -> c.eventScore
        PlayEvent.TURNOVER -> c.eventTurnover
        PlayEvent.FIRST_DOWN -> c.eventFirstDown
        PlayEvent.PENALTY -> c.eventPenalty
        null -> Color.Transparent
    }
    Row(modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
        Box(Modifier.width(3.dp).fillMaxHeight().background(edge))
        Row(Modifier.padding(start = NdTheme.spacing.s, top = NdTheme.spacing.xs, bottom = NdTheme.spacing.xs)) {
            Text(
                downDistance,
                style = NdTheme.type.label,
                color = c.chalkDim,
                modifier = Modifier.width(88.dp),
            )
            Row(verticalAlignment = Alignment.Top) {
                if (event == PlayEvent.PENALTY) {
                    PenaltyFlag(Modifier.padding(top = 2.dp, end = NdTheme.spacing.xs))
                }
                Column { Text(text, style = NdTheme.type.body, color = c.chalk) }
            }
        }
    }
}

/** A thrown penalty flag: a short pole and a yellow pennant that falls at its tip. */
@Composable
fun PenaltyFlag(modifier: Modifier = Modifier) {
    val c = NdTheme.colors
    Canvas(modifier.size(18.dp).semantics { contentDescription = "Penalty flag" }) {
        val w = size.width
        val h = size.height
        val line = w * 0.09f
        // The pole, leaning as if just thrown.
        drawLine(c.flagLine, Offset(w * 0.18f, h * 0.95f), Offset(w * 0.30f, h * 0.08f), line, StrokeCap.Round)
        val cloth = Path().apply {
            moveTo(w * 0.30f, h * 0.08f)
            cubicTo(w * 0.55f, h * 0.0f, w * 0.70f, h * 0.22f, w * 0.95f, h * 0.14f)
            lineTo(w * 0.88f, h * 0.58f)
            cubicTo(w * 0.65f, h * 0.66f, w * 0.48f, h * 0.44f, w * 0.25f, h * 0.52f)
            close()
        }
        drawPath(cloth, c.flag)
        drawPath(cloth, c.flagLine, style = Stroke(width = line * 0.6f))
    }
}

@Preview(name = "Night")
@Composable
private fun LogNight() = PreviewFrame(dark = true) { Log() }

@Preview(name = "Day")
@Composable
private fun LogDay() = PreviewFrame(dark = false) { Log() }

@Preview(name = "Night 1.5x", fontScale = 1.5f)
@Composable
private fun LogLarge() = PreviewFrame(dark = true) { Log() }

@Composable
private fun Log() = Column {
    PlayLogEntry("3rd & 7", "Harlan pass short right to Okafor, +9. First down.", event = PlayEvent.FIRST_DOWN)
    PlayLogEntry("2nd & 7", "A flag downfield: pass interference, 12 yards.", event = PlayEvent.PENALTY)
    PlayLogEntry("2nd & 7", "Dunn run middle, +0.")
    PlayLogEntry("1st & 10", "Harlan sacked, −3.")
}
