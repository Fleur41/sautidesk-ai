package com.sautidesk.app

import androidx.annotation.DrawableRes
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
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
import com.sautidesk.calls.CallScreen
import com.sautidesk.calls.CallsScreen
import com.sautidesk.dashboard.DashboardScreen
import com.sautidesk.designsystem.R
import com.sautidesk.designsystem.SautiColors
import com.sautidesk.network.SautiDeskApi

private enum class Tab(val label: String, @param:DrawableRes val icon: Int) {
    Home("Home", R.drawable.ic_home),
    Calls("Calls", R.drawable.ic_calls),
    Bookings("Bookings", R.drawable.ic_bookings),
}

/** Everything behind the sign-in. This is the only place that knows how screens connect. */
@Composable
fun MainScreen(api: SautiDeskApi) {
    val nav = rememberNavController()
    val entry by nav.currentBackStackEntryAsState()
    val route = entry?.destination?.route
    val back: () -> Unit = { if (nav.previousBackStackEntry != null) nav.popBackStack() }
    val openCall = { id: String -> nav.open("call/$id") }

    Scaffold(
        containerColor = SautiColors.Midnight,
        bottomBar = { if (Tab.entries.any { it.name == route }) BottomBar(nav, route) },
    ) { inner ->
        NavHost(nav, Tab.Home.name, Modifier.padding(inner).consumeWindowInsets(inner)) {
            composable(Tab.Home.name) { DashboardScreen(api, openCall) }
            composable(Tab.Calls.name) { CallsScreen(api, openCall) }
            composable("call/{id}") { CallScreen(api, it.recordId, back) }
            composable(Tab.Bookings.name) {
                BookingsScreen(api, onOpen = { id -> nav.open("booking/$id") }, onCreate = { nav.open("new-booking") })
            }
            composable("booking/{id}") {
                val id = it.recordId
                BookingScreen(api, id, back, onEdit = { nav.open("booking/$id/edit") }, onOpenCall = openCall)
            }
            composable("booking/{id}/edit") { BookingFormScreen(api, it.recordId, back, onSaved = { back() }) }
            composable("new-booking") {
                BookingFormScreen(api, null, back) { id ->
                    nav.navigate("booking/$id") { popUpTo(Tab.Bookings.name) }
                }
            }
        }
    }
}

/** Not named "id", because an entry already has one of its own. */
private val NavBackStackEntry.recordId get() = requireNotNull(arguments?.getString("id"))

/** A quick double tap must not open the same screen twice. */
private fun NavHostController.open(route: String) = navigate(route) { launchSingleTop = true }

@Composable
private fun BottomBar(nav: NavHostController, route: String?) = NavigationBar(containerColor = SautiColors.Card) {
    Tab.entries.forEach { tab ->
        NavigationBarItem(
            selected = tab.name == route,
            onClick = {
                nav.navigate(tab.name) {
                    popUpTo(nav.graph.findStartDestination().id) { saveState = true }
                    launchSingleTop = true
                    restoreState = true
                }
            },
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
