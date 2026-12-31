package com.sautidesk.designsystem

import androidx.annotation.DrawableRes
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.sin

/** The logo and the name. */
@Composable
fun Brand(modifier: Modifier = Modifier) =
    Row(modifier, Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
        Image(painterResource(R.drawable.ic_logo), null, Modifier.size(30.dp))
        Text(
            buildAnnotatedString {
                append("SautiDesk ")
                withStyle(SpanStyle(SautiColors.Lime)) { append("AI") }
            },
            style = MaterialTheme.typography.titleLarge,
        )
    }

@Composable
fun ScreenHeader(title: String, subtitle: String, action: @Composable () -> Unit = {}) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(Modifier.padding(bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Brand(Modifier.weight(1f))
            action()
        }
        Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineLarge)
        Text(subtitle, color = SautiColors.Muted, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
fun SautiCard(
    modifier: Modifier = Modifier,
    color: Color = SautiColors.Card,
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val body = @Composable {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(6.dp), content = content)
    }
    val shape = MaterialTheme.shapes.large
    if (onClick == null) {
        Surface(modifier, shape = shape, color = color, contentColor = SautiColors.Text, content = body)
    } else {
        Surface(onClick, modifier, shape = shape, color = color, contentColor = SautiColors.Text, content = body)
    }
}

/** The big teal card at the top of a screen, with the sound of the agent along its foot. */
@Composable
fun HeroCard(label: String, title: String, moving: Boolean, content: @Composable ColumnScope.() -> Unit) =
    Surface(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large, contentColor = SautiColors.Text) {
        Column(
            Modifier.background(Brush.linearGradient(listOf(SautiColors.TealDeep, SautiColors.Card))).padding(22.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(label, color = SautiColors.Teal, style = MaterialTheme.typography.labelMedium)
            Text(title, style = MaterialTheme.typography.headlineLarge)
            Waveform(moving = moving)
            content()
        }
    }

/** Initials in a circle, or a phone for a caller without a name. */
@Composable
fun Avatar(name: String) = Surface(shape = CircleShape, color = SautiColors.TealDeep, contentColor = SautiColors.Teal) {
    Box(Modifier.size(44.dp).clearAndSetSemantics {}, contentAlignment = Alignment.Center) {
        val letters = initials(name)
        if (letters.isEmpty()) {
            Icon(painterResource(R.drawable.ic_calls), null, Modifier.size(20.dp))
        } else {
            Text(letters, style = MaterialTheme.typography.labelLarge)
        }
    }
}

/** A quiet status with a dot, for lists. */
@Composable
fun Badge(text: String, color: Color, modifier: Modifier = Modifier) =
    Surface(modifier, shape = CircleShape, color = color.copy(alpha = 0.14f), contentColor = color) {
        Row(
            Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
            Arrangement.spacedBy(6.dp),
            Alignment.CenterVertically,
        ) {
            Box(Modifier.size(6.dp).background(color, CircleShape))
            Text(text, maxLines = 1, style = MaterialTheme.typography.labelMedium)
        }
    }

@Composable
fun StatusPill(text: String, active: Boolean, modifier: Modifier = Modifier) {
    Surface(
        modifier,
        shape = CircleShape,
        color = if (active) SautiColors.Lime else SautiColors.CardRaised,
        contentColor = if (active) SautiColors.Midnight else SautiColors.Text,
    ) {
        Text(text, Modifier.padding(horizontal = 14.dp, vertical = 6.dp), style = MaterialTheme.typography.labelMedium)
    }
}

@Composable
fun PrimaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    loading: Boolean = false,
    enabled: Boolean = true,
    @DrawableRes icon: Int? = null,
) {
    Button(
        onClick,
        modifier.fillMaxWidth().heightIn(min = 54.dp),
        enabled = enabled && !loading,
        shape = CircleShape,
    ) {
        if (loading) {
            CircularProgressIndicator(
                Modifier.size(22.dp).semantics { contentDescription = "Loading" },
                strokeWidth = 2.dp,
            )
        } else {
            icon?.let { Icon(painterResource(it), null, Modifier.padding(end = 8.dp).size(32.dp)) }
            Text(text, textAlign = TextAlign.Center, style = MaterialTheme.typography.titleMedium)
        }
    }
}

/** For the actions beside the main one. [danger] is for ending, cancelling and deleting; [accent] opens the main thing. */
@Composable
fun SecondaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    danger: Boolean = false,
    accent: Boolean = false,
) {
    Button(
        onClick,
        modifier.heightIn(min = 54.dp),
        enabled = enabled,
        shape = CircleShape,
        colors = ButtonDefaults.buttonColors(
            containerColor = when {
                danger -> SautiColors.DangerDeep
                accent -> SautiColors.TealDeep
                else -> SautiColors.CardRaised
            },
            contentColor = when {
                danger -> SautiColors.Danger
                accent -> SautiColors.Teal
                else -> SautiColors.Text
            },
        ),
    ) { Text(text, textAlign = TextAlign.Center, style = MaterialTheme.typography.titleMedium) }
}

/** A call in a list. */
@Composable
fun RowCard(title: String, status: String, active: Boolean, text: String?, footer: String?, onClick: () -> Unit) =
    SautiCard(Modifier.fillMaxWidth(), onClick = onClick) {
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Avatar(title)
            Column(Modifier.weight(1f), Arrangement.spacedBy(6.dp)) {
                Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium)
                Badge(status, if (active) SautiColors.Teal else SautiColors.Muted)
                text?.let {
                    Text(
                        it,
                        color = SautiColors.Muted,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
                footer?.let { Text(it, color = SautiColors.Muted, style = MaterialTheme.typography.bodySmall) }
            }
        }
    }

/**
 * Keeps what is typed itself: a [value] that comes back through a view model is a moment late, and
 * writing that late copy into the box would drop letters typed in between.
 */
@Composable
fun SautiTextField(
    value: String,
    onChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    keyboard: KeyboardOptions = KeyboardOptions.Default,
    singleLine: Boolean = true,
    maxLength: Int = 120,
) {
    var text by remember { mutableStateOf(value) }
    val onTheirWay = remember { ArrayDeque<String>() } // Reported, and not come back yet.
    LaunchedEffect(value) {
        if (value in onTheirWay) {
            while (onTheirWay.removeFirst() != value) Unit
        } else {
            text = value // Changed from outside, such as a line that was sent and cleared.
        }
    }
    OutlinedTextField(
        text,
        {
            val typed = it.take(maxLength)
            if (typed != text) {
                text = typed
                onTheirWay += typed
                onChange(typed)
            }
        },
        modifier.fillMaxWidth(),
        label = { Text(label) },
        singleLine = singleLine,
        shape = MaterialTheme.shapes.medium,
        keyboardOptions = keyboard,
    )
}

/** An icon at the start of a card that opens something. */
@Composable
fun IconTile(@DrawableRes icon: Int) =
    Surface(shape = MaterialTheme.shapes.small, color = SautiColors.TealDeep, contentColor = SautiColors.Teal) {
        Icon(painterResource(icon), null, Modifier.padding(10.dp).size(22.dp))
    }

/** The arrow at the end of a card that opens something. */
@Composable
fun OpenArrow() = Surface(shape = MaterialTheme.shapes.small, color = SautiColors.CardRaised, contentColor = SautiColors.Text) {
    Icon(painterResource(R.drawable.ic_chevron), null, Modifier.padding(8.dp).size(20.dp))
}

/** The whole row switches it, not only the small switch. */
@Composable
fun SwitchRow(title: String, text: String, checked: Boolean, onChange: (Boolean) -> Unit, enabled: Boolean = true) = Row(
    Modifier.fillMaxWidth().toggleable(checked, enabled, Role.Switch, onValueChange = onChange).padding(vertical = 6.dp),
    Arrangement.spacedBy(14.dp),
    Alignment.CenterVertically,
) {
    Column(Modifier.weight(1f), Arrangement.spacedBy(2.dp)) {
        Text(title, style = MaterialTheme.typography.titleMedium)
        Text(text, color = SautiColors.Muted, style = MaterialTheme.typography.bodyMedium)
    }
    Switch(checked, null, enabled = enabled)
}

/** Decoration for a call in progress. We get text and no audio, so it does not follow the sound. */
@Composable
fun Waveform(modifier: Modifier = Modifier, moving: Boolean = true) {
    if (moving) MovingWave(modifier) else Wave(modifier) { STILL }
}

private const val STILL = 1.2f

@Composable
private fun MovingWave(modifier: Modifier) {
    val phase = rememberInfiniteTransition().animateFloat(0f, 2 * PI.toFloat(), infiniteRepeatable(tween(2400, easing = LinearEasing)))
    Wave(modifier) { phase.value }
}

/** [phase] is read while drawing, so a moving wave does not rebuild the screen. */
@Composable
private fun Wave(modifier: Modifier, phase: () -> Float) {
    Canvas(modifier.fillMaxWidth().height(44.dp)) {
        val step = 8.dp.toPx()
        repeat((size.width / step).toInt()) { bar ->
            val height = size.height * (0.55f + 0.4f * sin(phase() + bar * 0.9f) * sin(bar * 0.37f))
            drawRoundRect(
                if (bar % 5 == 3) SautiColors.Lime else SautiColors.Teal,
                Offset(bar * step, (size.height - height) / 2),
                Size(4.dp.toPx(), height),
                CornerRadius(2.dp.toPx()),
            )
        }
    }
}
