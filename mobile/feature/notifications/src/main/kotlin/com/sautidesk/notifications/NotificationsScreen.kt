package com.sautidesk.notifications

import androidx.annotation.DrawableRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.sautidesk.designsystem.BackHeader
import com.sautidesk.designsystem.Badge
import com.sautidesk.designsystem.CollectWhileVisible
import com.sautidesk.designsystem.ErrorCard
import com.sautidesk.designsystem.MutedText
import com.sautidesk.designsystem.NextPage
import com.sautidesk.designsystem.R
import com.sautidesk.designsystem.SautiCard
import com.sautidesk.designsystem.SautiColors
import com.sautidesk.designsystem.ScreenList
import com.sautidesk.designsystem.timeAgo
import com.sautidesk.network.ApiException
import com.sautidesk.network.LiveEvent
import com.sautidesk.network.Notification
import com.sautidesk.network.Page
import com.sautidesk.network.SautiDeskApi
import com.sautidesk.network.firstPages
import com.sautidesk.network.plus
import java.time.Instant
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class NotificationsState(
    val list: Page<Notification>? = null,
    val refreshing: Boolean = true,
    val error: String? = null,
)

class NotificationsViewModel(private val api: SautiDeskApi) : ViewModel() {
    private val _state = MutableStateFlow(NotificationsState())
    val state: StateFlow<NotificationsState> = _state.asStateFlow()
    private var job: Job? = null

    /** [quiet] is for updates the user did not ask for, so no spinner appears. */
    fun load(quiet: Boolean = false) = run {
        _state.update { it.copy(refreshing = !quiet || it.list == null, error = null) }
        val list = firstPages(_state.value.list?.page ?: 1, api::notifications)
        _state.update { it.copy(list = list) }
    }

    fun loadMore() {
        val list = _state.value.list
        if (job?.isActive == true || list?.hasMore != true) return
        run {
            val next = list + api.notifications(list.page + 1)
            _state.update { it.copy(list = next) }
        }
    }

    fun read(item: Notification) {
        if (item.unread) mark({ it.id == item.id }) { api.readNotification(item.id) }
    }

    fun readAll() = mark({ true }) { api.readAllNotifications() }

    /** Shows the change at once. If the server refuses, the list goes back to what it was. */
    private fun mark(which: (Notification) -> Boolean, change: suspend () -> Unit) {
        job?.cancel() // An answer from before the change would undo it on the screen.
        val before = _state.value.list
        val now = Instant.now()
        _state.update { state ->
            state.copy(
                refreshing = false,
                list = before?.copy(items = before.items.map { if (it.unread && which(it)) it.copy(readAt = now) else it }),
            )
        }
        viewModelScope.launch {
            try {
                change()
                load(quiet = true)
            } catch (error: ApiException) {
                _state.update { it.copy(list = before, error = error.message) }
            }
        }
    }

    private fun run(work: suspend () -> Unit) {
        job?.cancel() // The newest request wins.
        job = viewModelScope.launch {
            try {
                work()
                _state.update { it.copy(refreshing = false) }
            } catch (error: ApiException) {
                _state.update { it.copy(refreshing = false, error = error.message) }
            }
        }
    }
}

@Composable
fun NotificationsScreen(
    api: SautiDeskApi,
    onBack: () -> Unit,
    onOpenCall: (id: String) -> Unit,
    onOpenBooking: (id: String) -> Unit,
) {
    val model = viewModel { NotificationsViewModel(api) }
    val state by model.state.collectAsStateWithLifecycle()
    LifecycleResumeEffect(model) {
        model.load(quiet = true)
        onPauseOrDispose {}
    }
    CollectWhileVisible(api.events) {
        if (it == LiveEvent.NotificationCreated || it == LiveEvent.Connected) model.load(quiet = true)
    }
    ScreenList(state.refreshing, { model.load() }) {
        item { BackHeader("Notifications", onBack) }
        item { MutedText("Missed calls, bookings and callers who need a person.") }
        state.error?.let { message -> item { ErrorCard(message) { model.load() } } }
        val list = state.list ?: return@ScreenList
        if (list.items.isEmpty()) item { MutedText("Nothing yet. Alerts appear here as calls and bookings come in.") }
        if (list.items.any { it.unread }) item { TextButton(model::readAll) { Text("Mark all as read") } }
        items(list.items, { it.id }) { item ->
            NotificationCard(item) {
                model.read(item)
                val (booking, call) = item.appointmentId to item.callId
                if (booking != null) onOpenBooking(booking) else if (call != null) onOpenCall(call)
            }
        }
        if (list.hasMore && state.error == null) item { NextPage(list.page, model::loadMore) }
    }
}

private class Look(@param:DrawableRes val icon: Int, val color: Color)

private fun look(type: String) = when (type) {
    "missed_call" -> Look(R.drawable.ic_calls, SautiColors.Danger)
    "escalation" -> Look(R.drawable.ic_customers, SautiColors.Amber)
    "appointment_created", "appointment_changed" -> Look(R.drawable.ic_bookings, SautiColors.Teal)
    "appointment_cancelled" -> Look(R.drawable.ic_bookings, SautiColors.Muted)
    "appointment_reminder" -> Look(R.drawable.ic_hours, SautiColors.Teal)
    else -> Look(R.drawable.ic_alerts, SautiColors.Muted)
}

@Composable
private fun NotificationCard(item: Notification, onOpen: () -> Unit) = SautiCard(
    Modifier.fillMaxWidth().semantics { stateDescription = if (item.unread) "Unread" else "Read" },
    if (item.unread) SautiColors.CardRaised else SautiColors.Card,
    onOpen,
) {
    val look = look(item.type)
    Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        Surface(shape = CircleShape, color = look.color.copy(alpha = 0.14f), contentColor = look.color) {
            Icon(painterResource(look.icon), null, Modifier.padding(11.dp).size(22.dp))
        }
        Column(Modifier.weight(1f), Arrangement.spacedBy(4.dp)) {
            Text(item.title, style = MaterialTheme.typography.titleMedium)
            if (item.body.isNotBlank()) MutedText(item.body)
            Text(
                timeAgo(item.createdAt, Instant.now()),
                color = SautiColors.Muted,
                style = MaterialTheme.typography.bodySmall,
            )
        }
        if (item.unread) Badge("New", SautiColors.Lime)
    }
}
