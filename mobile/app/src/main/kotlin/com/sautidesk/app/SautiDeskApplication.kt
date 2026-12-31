package com.sautidesk.app

import android.app.Application
import android.content.Context
import androidx.core.content.edit
import com.sautidesk.network.SautiDeskApi
import com.sautidesk.network.SavedResponses
import com.sautidesk.network.SessionStore
import com.sautidesk.network.Tokens
import java.io.File
import kotlin.concurrent.thread

class SautiDeskApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        keepPushInStep(this)
    }

    val api by lazy {
        // Private to the app and never backed up, like the session.
        val saved = SavedResponses(File(noBackupFilesDir, "saved"))
        thread { saved.prune() }
        SautiDeskApi(BuildConfig.API_URL, PreferencesSessionStore(this), saved = saved)
    }
}

/** Kept in the app's private storage, which other apps cannot read, and left out of backups. */
private class PreferencesSessionStore(context: Context) : SessionStore {
    private val preferences = context.getSharedPreferences("session", Context.MODE_PRIVATE)

    override fun load(): Tokens? {
        val access = preferences.getString("access", null) ?: return null
        val refresh = preferences.getString("refresh", null) ?: return null
        return Tokens(access, refresh)
    }

    override fun save(tokens: Tokens?) = preferences.edit {
        if (tokens == null) {
            clear()
        } else {
            putString("access", tokens.access)
            putString("refresh", tokens.refresh)
        }
    }
}
