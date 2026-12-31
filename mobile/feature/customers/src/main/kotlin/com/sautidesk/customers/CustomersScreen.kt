package com.sautidesk.customers

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.sautidesk.designsystem.Avatar
import com.sautidesk.designsystem.BackHeader
import com.sautidesk.designsystem.Chips
import com.sautidesk.designsystem.CollectWhileVisible
import com.sautidesk.designsystem.ErrorCard
import com.sautidesk.designsystem.MutedText
import com.sautidesk.designsystem.NextPage
import com.sautidesk.designsystem.OpenArrow
import com.sautidesk.designsystem.PrimaryButton
import com.sautidesk.designsystem.R
import com.sautidesk.designsystem.SautiCard
import com.sautidesk.designsystem.SautiTextField
import com.sautidesk.designsystem.ScreenList
import com.sautidesk.designsystem.dayAndTime
import com.sautidesk.network.ApiException
import com.sautidesk.network.Customer
import com.sautidesk.network.LiveEvent
import com.sautidesk.network.Page
import com.sautidesk.network.SautiDeskApi
import com.sautidesk.network.firstPages
import com.sautidesk.network.plus
import java.time.ZoneId
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class CustomersState(
    val query: String = "",
    val newestFirst: Boolean = false,
    val list: Page<Customer>? = null,
    val zone: ZoneId? = null,
    val refreshing: Boolean = true,
    val error: String? = null,
)

class CustomersViewModel(private val api: SautiDeskApi) : ViewModel() {
    private val _state = MutableStateFlow(CustomersState())
    val state: StateFlow<CustomersState> = _state.asStateFlow()
    private var job: Job? = null

    fun search(query: String) {
        _state.update { it.copy(query = query) }
        load(pages = 1, quiet = true, wait = 300)
    }

    fun sort(newestFirst: Boolean) {
        _state.update { it.copy(newestFirst = newestFirst) }
        load(pages = 1)
    }

    /** [quiet] is for updates the user did not ask for, so no spinner appears. */
    fun load(pages: Int = _state.value.list?.page ?: 1, quiet: Boolean = false, wait: Long = 0) = run {
        _state.update { it.copy(refreshing = !quiet || it.list == null, error = null) }
        delay(wait)
        val (zone, list) = coroutineScope {
            val zone = async { _state.value.zone ?: ZoneId.of(api.business().timezone) }
            val list = firstPages(pages, ::fetch)
            zone.await() to list
        }
        _state.update { it.copy(list = list, zone = zone) }
    }

    fun loadMore() {
        val list = _state.value.list
        if (job?.isActive == true || list?.hasMore != true) return
        run {
            val next = list + fetch(list.page + 1)
            _state.update { it.copy(list = next) }
        }
    }

    private suspend fun fetch(page: Int) = with(_state.value) { api.customers(page, query, newestFirst) }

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
fun CustomersScreen(api: SautiDeskApi, onBack: () -> Unit, onOpen: (id: String) -> Unit, onAdd: () -> Unit) {
    val model = viewModel { CustomersViewModel(api) }
    val state by model.state.collectAsStateWithLifecycle()
    LifecycleResumeEffect(model) {
        model.load(quiet = true)
        onPauseOrDispose {}
    }
    CollectWhileVisible(api.events) {
        // A new caller becomes a customer by themselves.
        if (it is LiveEvent.CallChanged || it == LiveEvent.Connected) model.load(quiet = true)
    }
    ScreenList(state.refreshing, { model.load() }) {
        item { BackHeader("Customers", onBack) }
        item { MutedText("Everyone who has called or booked.") }
        item { PrimaryButton("Add customer", onAdd, icon = R.drawable.ic_add) }
        item { SautiTextField(state.query, model::search, "Search by name, phone or email", maxLength = 100) }
        item {
            Chips {
                FilterChip(!state.newestFirst, { model.sort(false) }, { Text("Name, A to Z") })
                FilterChip(state.newestFirst, { model.sort(true) }, { Text("Newest first") })
            }
        }
        state.error?.let { message -> item { ErrorCard(message) { model.load() } } }
        val list = state.list ?: return@ScreenList
        val zone = state.zone ?: return@ScreenList
        if (list.items.isEmpty()) item {
            MutedText(if (state.query.isBlank()) "No customers yet. New callers are added by themselves." else "No customers match.")
        }
        items(list.items, { it.id }) { CustomerCard(it, zone) { onOpen(it.id) } }
        if (list.hasMore && state.error == null) item { NextPage(list.page, model::loadMore) }
    }
}

@Composable
private fun CustomerCard(customer: Customer, zone: ZoneId, onOpen: () -> Unit) =
    SautiCard(Modifier.fillMaxWidth(), onClick = onOpen) {
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Avatar(customer.name)
            Column(Modifier.weight(1f), Arrangement.spacedBy(3.dp)) {
                Text(
                    customer.displayName,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.titleMedium,
                )
                if (customer.name.isNotBlank()) MutedText(customer.phone)
                val last = customer.lastCallAt
                MutedText(if (last == null) "No calls yet" else "${calls(customer.totalCalls)} · last ${dayAndTime(last, zone)}")
            }
            OpenArrow()
        }
    }

private fun calls(count: Int) = if (count == 1) "1 call" else "$count calls"
