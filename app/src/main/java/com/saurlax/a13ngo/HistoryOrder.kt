package com.saurlax.a13ngo

import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import org.json.JSONArray

// As in Web UI, order is a local display preference within each project and activity group.
internal class HistoryOrder(private val preferences: SharedPreferences) {
    var revision by mutableIntStateOf(0)
        private set

    private fun saved(group: String): List<String> {
        val ids = JSONArray(preferences.getString("order:$group", "[]"))
        return List(ids.length()) { ids.getString(it) }
    }

    fun arrange(section: HistorySection): List<HistoryThread> {
        val ranks = saved(section.id).withIndex().associate { it.value to it.index }
        return section.threads.sortedWith(compareBy({ it.bucket }, { ranks[it.thread.id] ?: Int.MAX_VALUE }))
    }

    fun move(group: String, rows: List<HistoryThread>, index: Int, delta: Int) {
        val peers = rows.filter { it.bucket == rows[index].bucket }
        val ids = (saved(group) + peers.map { it.thread.id }).distinct().toMutableList()
        val id = rows[index].thread.id
        val target = rows[index + delta].thread.id
        ids.remove(id)
        ids.add(ids.indexOf(target) + if (delta > 0) 1 else 0, id)
        preferences.edit().putString("order:$group", JSONArray(ids).toString()).apply()
        revision++
    }
}

internal val HistoryThread.bucket: Int
    get() = when {
        !inactive || activeWorkers > 0 || pending -> 0
        unread -> 1
        starred -> 2
        else -> 3
    }
