package com.sautidesk.app

import androidx.annotation.DrawableRes
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.sautidesk.bookings.BookingFormScreen
import com.sautidesk.bookings.BookingScreen
import com.sautidesk.bookings.BookingsScreen
import com.sautidesk.bookings.Shown
import com.sautidesk.calls.CallGroup
import com.sautidesk.calls.CallScreen
import com.sautidesk.calls.CallsScreen
import com.sautidesk.customers.CustomerFormScreen
import com.sautidesk.customers.CustomerScreen
import com.sautidesk.customers.CustomersScreen
import com.sautidesk.dashboard.DashboardScreen
import com.sautidesk.designsystem.OfflineBanner
import com.sautidesk.designsystem.R
import com.sautidesk.designsystem.SautiColors
import com.sautidesk.network.SautiDeskApi
import com.sautidesk.notifications.NotificationsScreen
import com.sautidesk.settings.SettingsScreen

private enum class Tab(val label: String, @param:DrawableRes val icon: Int) {
    Home("Home", R.drawable.ic_home),
    Calls("Calls", R.drawable.ic_calls),
    Bookings("Bookings", R.drawable.ic_bookings),
    Settings("Settings", R.drawable.ic_settings),
}

/** The customer is left out when they are chosen in the form. */
private const val NEW_BOOKING = "new-booking?customer={customer}"

/**
 * Everything behind the sign-in. This is the only place that knows how screens connect.
 * [asked] is the screen to open first, from a notification.
 */
@Composable
fun MainScreen(api: SautiDeskApi, asked: String?, onAskedShown: () -> Unit) {
    val nav = rememberNavController()
    val entry by nav.currentBackStackEntryAsState()
    val route = entry?.destination?.route
    val savedAt by api.savedAt.collectAsStateWithLifecycle()
    val back: () -> Unit = { if (nav.previousBackStackEntry != null) nav.popBackStack() }
    // What a number on Home asks the next tab to show.
    var calls by rememberSaveable { mutableStateOf<CallGroup?>(null) }
    var bookings by rememberSaveable { mutableStateOf<Shown?>(null) }
    val openCall = { id: String -> nav.open("call/$id") }
    val openBooking = { id: String -> nav.open("booking/$id") }
    val openCustomer = { id: String -> nav.open("customer/$id") }

    Scaffold(
        containerColor = SautiColors.Midnight,
        topBar = { savedAt?.let { OfflineBanner(it) } },
        bottomBar = { if (Tab.entries.any { it.name == route }) BottomBar(nav, route) },
    ) { inner ->
        NavHost(nav, Tab.Home.name, Modifier.padding(inner).consumeWindowInsets(inner)) {
            composable(Tab.Home.name) {
                DashboardScreen(
                    api, openCall,
                    onAddBooking = { nav.open("new-booking") },
                    onViewCalls = { nav.show(Tab.Calls) },
                    onAnswered = { calls = CallGroup.Answered; nav.show(Tab.Calls) },
                    onMissed = { calls = CallGroup.Missed; nav.show(Tab.Calls) },
                    onBookings = { bookings = Shown.Upcoming; nav.show(Tab.Bookings) },
                    onAgentSetup = { nav.show(Tab.Settings) },
                    onCustomers = { nav.open("customers") },
                    onNotifications = { nav.open("notifications") },
                )
            }
            composable(Tab.Calls.name) { CallsScreen(api, calls, { calls = null }, openCall) }
            composable("call/{id}") { CallScreen(api, it.recordId, back, openCustomer) }
            composable(Tab.Bookings.name) {
                BookingsScreen(api, bookings, { bookings = null }, openBooking, onCreate = { nav.open("new-booking") })
            }
            composable("booking/{id}") {
                val id = it.recordId
                BookingScreen(api, id, back, { nav.open("booking/$id/edit") }, openCall, openCustomer)
            }
            composable("booking/{id}/edit") { BookingFormScreen(api, it.recordId, back, onSaved = { back() }) }
            composable(Tab.Settings.name) { SettingsScreen(api) }
            composable(NEW_BOOKING) {
                BookingFormScreen(api, null, back, it.arguments?.getString("customer")) { id ->
                    nav.navigate("booking/$id") { popUpTo(NEW_BOOKING) { inclusive = true } }
                }
            }
            composable("notifications") { NotificationsScreen(api, back, openCall, openBooking) }
            composable("customers") { CustomersScreen(api, back, openCustomer) { nav.open("new-customer") } }
            composable("customer/{id}") {
                val id = it.recordId
                CustomerScreen(
                    api, id, back,
                    onEdit = { nav.open("customer/$id/edit") },
                    onBook = { nav.open("new-booking?customer=$id") },
                    openBooking, openCall,
                )
            }
            composable("customer/{id}/edit") { CustomerFormScreen(api, it.recordId, back, onSaved = { back() }) }
            composable("new-customer") {
                CustomerFormScreen(api, null, back) { id ->
                    nav.navigate("customer/$id") { popUpTo("new-customer") { inclusive = true } }
                }
            }
        }
    }

    AskForNotifications()
    LaunchedEffect(asked) {
        if (asked != null) {
            nav.navigate(asked) // Not open(): another call may be showing, and would stay.
            onAskedShown()
        }
    }
}

/** Not named "id", because an entry already has one of its own. */
private val NavBackStackEntry.recordId get() = requireNotNull(arguments?.getString("id"))

/** A quick double tap must not open the same screen twice. */
private fun NavHostController.open(route: String) = navigate(route) { launchSingleTop = true }

/** Each tab keeps its place while another one is open. */
private fun NavHostController.show(tab: Tab) = navigate(tab.name) {
    popUpTo(graph.findStartDestination().id) { saveState = true }
    launchSingleTop = true
    restoreState = true
}

@Composable
private fun BottomBar(nav: NavHostController, route: String?) = NavigationBar(
    Modifier.navigationBarsPadding().padding(horizontal = 12.dp, vertical = 8.dp).clip(MaterialTheme.shapes.large),
    containerColor = SautiColors.Card,
    windowInsets = WindowInsets(0),
) {
    Tab.entries.forEach { tab ->
        NavigationBarItem(
            selected = tab.name == route,
            onClick = { nav.show(tab) },
            icon = { Icon(painterResource(tab.icon), null) },
            label = { Text(tab.label) },
            colors = NavigationBarItemDefaults.colors(
                selectedIconColor = SautiColors.Teal,
                selectedTextColor = SautiColors.Teal,
                indicatorColor = SautiColors.TealDeep,
                unselectedIconColor = SautiColors.Muted,
                unselectedTextColor = SautiColors.Muted,
            ),
        )
    }
}
