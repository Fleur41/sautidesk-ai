package com.sautidesk.designsystem

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.sin

@Composable
fun ScreenHeader(title: String, subtitle: String, modifier: Modifier = Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("SautiDesk", color = SautiColors.Teal, style = MaterialTheme.typography.titleMedium)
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

@Composable
fun StatusPill(text: String, active: Boolean, modifier: Modifier = Modifier) {
    Surface(
        modifier,
        shape = CircleShape,
        color = if (active) SautiColors.Teal else SautiColors.CardRaised,
        contentColor = if (active) SautiColors.Midnight else SautiColors.Text,
    ) {
        Text(text, Modifier.padding(horizontal = 14.dp, vertical = 5.dp), style = MaterialTheme.typography.labelMedium)
    }
}

@Composable
fun PrimaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    loading: Boolean = false,
    enabled: Boolean = true,
) {
    Button(
        onClick,
        modifier.fillMaxWidth().heightIn(min = 54.dp),
        enabled = enabled && !loading,
        shape = MaterialTheme.shapes.medium,
    ) {
        if (loading) {
            CircularProgressIndicator(
                Modifier.size(22.dp).semantics { contentDescription = "Loading" },
                strokeWidth = 2.dp,
            )
        } else {
            Text(text, style = MaterialTheme.typography.titleMedium)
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
        modifier.heightIn(min = 50.dp),
        enabled = enabled,
        shape = MaterialTheme.shapes.medium,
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
    ) { Text(text, style = MaterialTheme.typography.titleMedium) }
}

/** A call or booking in a list. */
@Composable
fun RowCard(title: String, pill: String, active: Boolean, text: String?, footer: String?, onClick: () -> Unit) =
    SautiCard(Modifier.fillMaxWidth(), onClick = onClick) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                title,
                Modifier.weight(1f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.titleMedium,
            )
            StatusPill(pill, active)
        }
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

@Composable
fun SautiTextField(
    value: String,
    onChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    keyboard: KeyboardOptions = KeyboardOptions.Default,
    singleLine: Boolean = true,
    maxLength: Int = 120,
) = OutlinedTextField(
    value,
    { onChange(it.take(maxLength)) },
    modifier.fillMaxWidth(),
    label = { Text(label) },
    singleLine = singleLine,
    shape = MaterialTheme.shapes.medium,
    keyboardOptions = keyboard,
)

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
fun Waveform(modifier: Modifier = Modifier) {
    val phase by rememberInfiniteTransition().animateFloat(0f, 2 * PI.toFloat(), infiniteRepeatable(tween(2400, easing = LinearEasing)))
    Canvas(modifier.fillMaxWidth().height(44.dp)) {
        val step = 8.dp.toPx()
        repeat((size.width / step).toInt()) { bar ->
            val height = size.height * (0.55f + 0.4f * sin(phase + bar * 0.9f) * sin(bar * 0.37f))
            drawRoundRect(
                if (bar % 5 == 3) SautiColors.Lime else SautiColors.Teal,
                Offset(bar * step, (size.height - height) / 2),
                Size(4.dp.toPx(), height),
                CornerRadius(2.dp.toPx()),
            )
        }
    }
}
