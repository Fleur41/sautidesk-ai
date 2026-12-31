package com.sautidesk.designsystem

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import java.time.Instant
import kotlinx.coroutines.flow.Flow

/** The frame every screen shares: pull to refresh, and a readable width on tablets. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ScreenList(
    refreshing: Boolean,
    onRefresh: () -> Unit,
    listState: LazyListState = rememberLazyListState(),
    content: LazyListScope.() -> Unit,
) {
    PullToRefreshBox(refreshing, onRefresh, Modifier.fillMaxSize().safeDrawingPadding()) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
            LazyColumn(
                Modifier.widthIn(max = 640.dp).fillMaxSize(),
                listState,
                contentPadding = PaddingValues(20.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
                content = content,
            )
        }
    }
}

/** Says that the screens show a saved copy, and how old it is. */
@Composable
fun OfflineBanner(savedAt: Instant) = Text(
    "Offline · showing a copy saved ${timeAgo(savedAt, Instant.now())}",
    Modifier
        .fillMaxWidth()
        .background(SautiColors.CardRaised)
        .statusBarsPadding()
        .padding(horizontal = 20.dp, vertical = 8.dp)
        .semantics { liveRegion = LiveRegionMode.Polite },
    color = SautiColors.Amber,
    textAlign = TextAlign.Center,
    style = MaterialTheme.typography.labelLarge,
)

@Composable
fun BackHeader(title: String, onBack: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        IconButton(onBack) { Icon(painterResource(R.drawable.ic_back), "Back") }
        Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineSmall)
    }
}

@Composable
fun SectionTitle(text: String) = Text(
    text,
    Modifier.padding(top = 10.dp).semantics { heading() },
    style = MaterialTheme.typography.titleLarge,
)

@Composable
fun ErrorText(message: String) = Text(
    message,
    Modifier.semantics { liveRegion = LiveRegionMode.Polite },
    color = MaterialTheme.colorScheme.error,
)

@Composable
fun ErrorCard(message: String, onRetry: () -> Unit) = SautiCard(Modifier.fillMaxWidth()) {
    ErrorText(message)
    PrimaryButton("Try again", onRetry)
}

@Composable
fun MutedText(text: String, modifier: Modifier = Modifier) =
    Text(text, modifier, color = SautiColors.Muted, style = MaterialTheme.typography.bodyMedium)

/** At the end of a list: asks for the next page when it scrolls into view. */
@Composable
fun NextPage(loadedPages: Int, onLoad: () -> Unit) {
    LaunchedEffect(loadedPages) { onLoad() }
    Box(Modifier.fillMaxWidth().padding(12.dp), contentAlignment = Alignment.Center) {
        CircularProgressIndicator(Modifier.semantics { contentDescription = "Loading more" })
    }
}

/** Choices that wrap onto more lines when they need to. */
@Composable
fun Chips(content: @Composable () -> Unit) = FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) { content() }

/** One name and value of a record, such as "Length" and "02:17". */
@Composable
fun Fact(name: String, value: String) = Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(16.dp)) {
    MutedText(name, Modifier.weight(0.35f))
    Text(value, Modifier.weight(0.65f), style = MaterialTheme.typography.bodyMedium)
}

/** Opens another app, such as the phone for "tel:". */
@Composable
fun LinkButton(text: String, uri: String) {
    val links = LocalUriHandler.current
    TextButton({
        try {
            links.openUri(uri)
        } catch (_: IllegalArgumentException) {
            // This device has no app for it.
        }
    }) { Text(text) }
}

/** Asks before something that cannot be undone. */
@Composable
fun ConfirmDialog(title: String, text: String, action: String, onConfirm: () -> Unit, onDismiss: () -> Unit) =
    AlertDialog(
        onDismiss,
        confirmButton = {
            TextButton({ onDismiss(); onConfirm() }) { Text(action, color = MaterialTheme.colorScheme.error) }
        },
        dismissButton = { TextButton(onDismiss) { Text("Keep") } },
        title = { Text(title) },
        text = { Text(text) },
    )

/** Listens only while the screen is visible. */
@Composable
fun <T> CollectWhileVisible(flow: Flow<T>, onEach: (T) -> Unit) {
    val owner = LocalLifecycleOwner.current
    val current by rememberUpdatedState(onEach)
    LaunchedEffect(flow, owner) {
        owner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) { flow.collect { current(it) } }
    }
}
