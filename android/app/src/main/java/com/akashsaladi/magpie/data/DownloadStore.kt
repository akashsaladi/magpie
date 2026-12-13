package com.akashsaladi.magpie.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.Executors

/** Live download tasks (memory only) and the saved-files history (a small JSON file). */
object DownloadStore {
    private val _tasks = MutableStateFlow<List<DownloadTask>>(emptyList())
    val tasks: StateFlow<List<DownloadTask>> = _tasks

    private val _history = MutableStateFlow<List<HistoryItem>>(emptyList())
    val history: StateFlow<List<HistoryItem>> = _history

    private lateinit var file: File
    private val writer = Executors.newSingleThreadExecutor()

    fun init(context: Context) {
        file = File(context.filesDir, "history.json")
        _history.value = runCatching { parse(file.readText()) }.getOrDefault(emptyList())
    }

    fun task(id: String) = _tasks.value.firstOrNull { it.id == id }

    fun addTask(task: DownloadTask) = _tasks.update { listOf(task) + it }

    fun updateTask(id: String, change: (DownloadTask) -> DownloadTask) =
        _tasks.update { list -> list.map { if (it.id == id) change(it) else it } }

    fun removeTask(id: String) = _tasks.update { list -> list.filterNot { it.id == id } }

    fun clearFinished() = _tasks.update { list -> list.filter { it.status.active } }

    fun addHistory(items: List<HistoryItem>) {
        if (items.isEmpty()) return
        _history.update { items + it }
        save()
    }

    fun removeHistory(id: String) {
        _history.update { list -> list.filterNot { it.id == id } }
        save()
    }

    fun clearHistory() {
        _history.value = emptyList()
        save()
    }

    private fun save() {
        val snapshot = _history.value
        writer.execute {
            val arr = JSONArray()
            snapshot.forEach {
                arr.put(JSONObject().put("id", it.id).put("name", it.name).put("uri", it.uri)
                    .put("mime", it.mime).put("size", it.size).put("time", it.time).put("source", it.source))
            }
            val tmp = File(file.path + ".tmp")
            tmp.writeText(arr.toString())
            tmp.renameTo(file)
        }
    }

    private fun parse(text: String): List<HistoryItem> {
        val arr = JSONArray(text)
        return (0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            HistoryItem(o.getString("id"), o.getString("name"), o.getString("uri"), o.getString("mime"),
                o.optLong("size"), o.optLong("time"), o.optString("source"))
        }
    }
}
