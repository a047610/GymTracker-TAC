package com.example.gymtrackermobile.data.local

import android.content.Context
import androidx.core.content.edit

/** Ligação à ponte, escrita pelo utilizador. Fica só na app e está excluída das cópias de segurança. */
class BridgeSettings(context: Context) {
    private val prefs = context.getSharedPreferences("ponte", Context.MODE_PRIVATE)

    val address: String get() = prefs.getString("address", null).orEmpty()
    val token: String get() = prefs.getString("token", null).orEmpty()

    fun save(address: String, token: String) = prefs.edit {
        putString("address", address)
        putString("token", token)
    }
}
