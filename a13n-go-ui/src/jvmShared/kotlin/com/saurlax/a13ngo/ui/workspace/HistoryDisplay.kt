package com.saurlax.a13ngo.ui.workspace

import androidx.compose.runtime.*
import com.saurlax.a13ngo.ui.HistoryThread

internal interface HistoryPreferences {
    fun order(group: String): List<String>
    fun saveOrder(group: String, ids: List<String>)
    var grouping: HistoryGrouping
    var fields: Set<HistoryField>
}

internal class HistoryDisplay(private val preferences: HistoryPreferences) {
    var grouping by mutableStateOf(preferences.grouping)
        private set
    var fields by mutableStateOf(preferences.fields)
        private set
    var collapsed by mutableStateOf(emptySet<String>())
    private val orders = mutableStateMapOf<String, List<String>>()

    fun groupBy(value: HistoryGrouping) {
        preferences.grouping = value
        grouping = value
    }

    fun toggle(field: HistoryField) {
        fields = if (field in fields) fields - field else fields + field
        preferences.fields = fields
    }

    private fun saved(group: String) = orders[group] ?: preferences.order(group)

    fun arrange(section: HistorySection): List<HistoryThread> {
        if (grouping != HistoryGrouping.Projects || section.id == "pinned") return section.threads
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
        preferences.saveOrder(group, ids)
        orders[group] = ids
    }
}

internal val HistoryThread.bucket: Int
    get() = when {
        !inactive || activeWorkers > 0 || pending -> 0
        unread -> 1
        starred -> 2
        else -> 3
    }

internal val LocalHistoryDisplay = staticCompositionLocalOf<HistoryDisplay> { error("Missing chat workspace") }
