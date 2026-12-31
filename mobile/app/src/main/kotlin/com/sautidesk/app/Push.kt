package com.sautidesk.app

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.RequestPermission
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import com.google.firebase.FirebaseApp
import com.google.firebase.messaging.FirebaseMessaging
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import com.sautidesk.designsystem.R as DesignR
import com.sautidesk.network.ApiException
import java.util.UUID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking

private enum class Channel(val label: String, val importance: Int) {
    Calls("Calls that need you", NotificationManager.IMPORTANCE_HIGH),
    Bookings("Bookings and reminders", NotificationManager.IMPORTANCE_DEFAULT),
}

/** False in a build without google-services.json. */
private fun hasFirebase(context: Context) = FirebaseApp.getApps(context).isNotEmpty()

/** The phone is known to Firebase only while someone is signed in. */
fun keepPushInStep(app: SautiDeskApplication) {
    if (!hasFirebase(app)) return
    val manager = app.getSystemService(NotificationManager::class.java)
    manager.createNotificationChannels(Channel.entries.map { NotificationChannel(it.name, it.label, it.importance) })
    CoroutineScope(SupervisorJob() + Dispatchers.Default).launch {
        var wasSignedIn = false
        app.api.signedIn.collect { signedIn ->
            // Registering again at every start is how a missed registration is made up for.
            if (signedIn) {
                FirebaseMessaging.getInstance().register()
            } else if (wasSignedIn) {
                FirebaseMessaging.getInstance().unregister()
                manager.cancelAll()
            }
            wasSignedIn = signedIn
        }
    }
}

/** onRegistered replaces onNewToken, which this check still asks for. */
@SuppressLint("MissingFirebaseInstanceTokenRefresh")
class PushService : FirebaseMessagingService() {
    private val api get() = (application as SautiDeskApplication).api

    /** Called on a background thread. */
    override fun onRegistered(installationId: String) {
        if (!api.signedIn.value) return
        try {
            runBlocking { api.registerDevice(installationId) }
        } catch (_: ApiException) {
            // Tried again at the next start.
        }
    }

    override fun onMessageReceived(message: RemoteMessage) {
        // A phone that signed out without a connection is still on the server's list.
        if (api.signedIn.value) show(message)
    }

    private fun show(message: RemoteMessage) {
        val data = message.data
        val title = data["title"] ?: return
        val channel = when (data["type"]) {
            "missed_call", "escalation" -> Channel.Calls
            else -> Channel.Bookings
        }
        val id = (message.messageId ?: title).hashCode()
        val open = Intent(this, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            .putExtra(CALL, data[CALL])
            .putExtra(APPOINTMENT, data[APPOINTMENT])
        val tap = PendingIntent.getActivity(
            this, id, open, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        fun builder() = Notification.Builder(this, channel.name)
            .setSmallIcon(DesignR.drawable.ic_alerts)
            .setColor(getColor(R.color.notification))
            .setContentTitle(title)
        // A locked phone shows the title, without the name or number.
        val locked = builder().build()
        val notification = builder()
            .setContentText(data["body"])
            .setStyle(Notification.BigTextStyle().bigText(data["body"]))
            .setContentIntent(tap)
            .setAutoCancel(true)
            .setVisibility(Notification.VISIBILITY_PRIVATE)
            .setPublicVersion(locked)
            .build()
        getSystemService(NotificationManager::class.java).notify(id, notification)
    }
}

private const val CALL = "call_id"
private const val APPOINTMENT = "appointment_id"

/** The screen a notification is about. Any app can start ours, so only real ids are accepted. */
fun Intent.askedScreen(): String? {
    fun id(name: String) = getStringExtra(name)?.let { runCatching { UUID.fromString(it) }.getOrNull() }
    return id(CALL)?.let { "call/$it" } ?: id(APPOINTMENT)?.let { "booking/$it" }
}

/** Android asks the user at most twice, whatever we do. */
@Composable
fun AskForNotifications() {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
    val context = LocalContext.current
    var asked by rememberSaveable { mutableStateOf(false) }
    val launcher = rememberLauncherForActivityResult(RequestPermission()) {}
    LaunchedEffect(Unit) {
        val permission = Manifest.permission.POST_NOTIFICATIONS
        val granted = context.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED
        if (!asked && !granted && hasFirebase(context)) {
            asked = true
            launcher.launch(permission)
        }
    }
}
