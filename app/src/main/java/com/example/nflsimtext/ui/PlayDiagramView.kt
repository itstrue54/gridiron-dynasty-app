package com.example.nflsimtext.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import com.example.nflsimtext.ui.PlayDiagram.Kind
import com.example.nflsimtext.ui.PlayDiagram.LineKind
import com.example.nflsimtext.ui.components.PrimaryButton
import com.nflsim.engine.playbook.Play
import com.example.nflsimtext.ui.theme.NdTheme
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

/** Yards shown: the backfield to the deep routes. */
private const val Y_MIN = -7f
private const val Y_MAX = 21f

/**
 * The window above the play call: the drawn play and, once the user has
 * [picked] one of his own, the button that snaps it. The play chips sit
 * below, often off screen by the time he taps one, so a pick scrolls the
 * window and its button back into view. [under] sits between the drawing
 * and the button: the audibles that go with the call.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun PlayCallWindow(
    drawing: PlayDiagram.Drawing,
    title: String,
    picked: Play?,
    confirm: String,
    under: @Composable () -> Unit = {},
    onConfirm: (Play) -> Unit,
) {
    val requester = remember { BringIntoViewRequester() }
    LaunchedEffect(picked) { if (picked != null) requester.bringIntoView() }
    Column(Modifier.bringIntoViewRequester(requester)) {
        PlayDiagramView(drawing, title)
        under()
        picked?.let { play ->
            PrimaryButton(confirm, { onConfirm(play) }, Modifier.fillMaxWidth().padding(top = NdTheme.spacing.s))
        }
    }
}

/**
 * The play, drawn: Os for the offence, Xs for the defence, routes and run
 * lanes with arrowheads, the first read in the pylon colour and each read
 * numbered in the order the quarterback goes through them. [title] says
 * whose call it is; the caption under it says the play in words.
 */
@Composable
fun PlayDiagramView(drawing: PlayDiagram.Drawing, title: String, modifier: Modifier = Modifier) {
    val c = NdTheme.colors
    val measurer = rememberTextMeasurer()
    val readStyle = NdTheme.type.label.copy(color = c.chalk)
    Column(
        modifier
            .fillMaxWidth()
            .background(c.turf, NdTheme.shapes.block)
            .padding(NdTheme.spacing.s)
            .clearAndSetSemantics { contentDescription = "$title: ${drawing.caption}" },
    ) {
        Text(title.uppercase(), style = NdTheme.type.label, color = c.chalkDim)
        // The same shape on a phone and a wide window: past its widest it centres.
        BoxWithConstraints(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            val (fieldWidth, fieldHeight) = PlayDiagram.fieldSize(maxWidth.value)
            Canvas(Modifier.width(fieldWidth.dp).height(fieldHeight.dp).padding(vertical = NdTheme.spacing.xs)) {
                val pad = 10.dp.toPx()
                fun at(s: PlayDiagram.Spot) = Offset(
                    pad + s.x * (size.width - 2 * pad),
                    size.height - (s.y - Y_MIN) / (Y_MAX - Y_MIN) * size.height,
                )
                // Yard lines every five, and the line of scrimmage.
                var yard = -5f
                while (yard <= Y_MAX) {
                    val y = at(PlayDiagram.Spot(0f, yard)).y
                    drawLine(c.turfLine, Offset(0f, y), Offset(size.width, y), strokeWidth = 1.dp.toPx())
                    yard += 5f
                }
                val los = at(PlayDiagram.Spot(0f, 0f)).y
                drawLine(c.chalkDim, Offset(0f, los), Offset(size.width, los), strokeWidth = 2.dp.toPx())

                drawing.zones.forEach { z ->
                    val centre = at(z.at)
                    val rx = z.rx * (size.width - 2 * pad)
                    val ry = z.ry / (Y_MAX - Y_MIN) * size.height
                    drawOval(c.stripe.copy(alpha = 0.16f), Offset(centre.x - rx, centre.y - ry), Size(rx * 2, ry * 2))
                    drawOval(c.stripe.copy(alpha = 0.5f), Offset(centre.x - rx, centre.y - ry), Size(rx * 2, ry * 2),
                        style = Stroke(1.dp.toPx()))
                }

                drawing.lines.forEach { line ->
                    val pts = line.points.map(::at)
                    val colour = when {
                        line.key -> c.pylon
                        line.kind == LineKind.BLITZ -> c.sitRedZone
                        else -> c.chalkDim
                    }
                    val width = (if (line.key) 3 else 2).dp.toPx()
                    val dashed = line.kind == LineKind.FAKE || line.kind == LineKind.MAN
                    val effect = if (dashed) PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 4.dp.toPx())) else null
                    pts.zipWithNext().forEach { (a, b) ->
                        drawLine(colour, a, b, strokeWidth = width, cap = StrokeCap.Round, pathEffect = effect)
                    }
                    if (pts.size >= 2) {
                        val (a, b) = pts[pts.size - 2] to pts.last()
                        when (line.kind) {
                            LineKind.BLOCK -> blockBar(colour, a, b, width)
                            LineKind.ROUTE, LineKind.RUN, LineKind.BLITZ -> arrowHead(colour, a, b, width)
                            else -> Unit
                        }
                    }
                }

                val r = 5.5.dp.toPx()
                val defending = drawing.defense.isNotEmpty()
                drawing.offense.forEach { m ->
                    val p = at(m.at)
                    val ink = if (defending) c.chalkDim.copy(alpha = 0.6f) else c.chalk
                    if (m.key) drawCircle(c.pylon, r, p)
                    else {
                        drawCircle(c.turf, r, p)
                        drawCircle(ink, r, p, style = Stroke(2.dp.toPx()))
                    }
                    if (m.kind == Kind.QB) drawCircle(ink, r * 0.35f, p)
                    // His place in the progression, under and beside him.
                    m.read?.let { n ->
                        val text = measurer.measure(n.toString(), readStyle)
                        drawText(text, topLeft = Offset(p.x + r * 0.7f, p.y + r * 0.7f))
                    }
                }
                drawing.defense.forEach { m ->
                    val p = at(m.at)
                    val w = 2.5.dp.toPx()
                    drawLine(c.chalk, Offset(p.x - r, p.y - r), Offset(p.x + r, p.y + r), strokeWidth = w, cap = StrokeCap.Round)
                    drawLine(c.chalk, Offset(p.x - r, p.y + r), Offset(p.x + r, p.y - r), strokeWidth = w, cap = StrokeCap.Round)
                }
            }
        }
        Text(drawing.caption, style = NdTheme.type.caption, color = c.chalk)
    }
}

private fun DrawScope.arrowHead(colour: Color, from: Offset, to: Offset, width: Float) {
    val angle = atan2(to.y - from.y, to.x - from.x)
    val len = 7.dp.toPx()
    listOf(angle + 2.6f, angle - 2.6f).forEach { a ->
        drawLine(colour, to, Offset(to.x + cos(a) * len, to.y + sin(a) * len), strokeWidth = width, cap = StrokeCap.Round)
    }
}

private fun DrawScope.blockBar(colour: Color, from: Offset, to: Offset, width: Float) {
    val angle = atan2(to.y - from.y, to.x - from.x) + (Math.PI / 2).toFloat()
    val half = 5.dp.toPx()
    drawLine(colour, Offset(to.x - cos(angle) * half, to.y - sin(angle) * half),
        Offset(to.x + cos(angle) * half, to.y + sin(angle) * half), strokeWidth = width, cap = StrokeCap.Round)
}
