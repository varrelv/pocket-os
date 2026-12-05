package com.github.gezimos.inkos.pocket.quick

import android.content.Context
import com.google.gson.Gson
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import java.util.UUID

data class TodoItem(val id: String = UUID.randomUUID().toString(), val text: String = "", val done: Boolean = false)

/** Local-only To-Do list: a small JSON file in app storage. Survives restarts; no account, no network. */
object PocketTodo {
    private const val FILE = "pocket_todo.json"
    private val gson = Gson()
    private val _items = MutableStateFlow<List<TodoItem>>(emptyList())
    val items: StateFlow<List<TodoItem>> = _items.asStateFlow()
    private var loaded = false

    private class Store(val items: List<TodoItem>? = null)

    @Synchronized
    fun load(ctx: Context) {
        if (loaded) return
        loaded = true
        try {
            val f = File(ctx.filesDir, FILE)
            if (f.isFile) _items.value = gson.fromJson(f.readText(), Store::class.java)?.items.orEmpty()
                .filter { it.text.isNotBlank() }
        } catch (_: Exception) {
        }
    }

    @Synchronized
    private fun save(ctx: Context, list: List<TodoItem>) {
        _items.value = list
        try {
            val f = File(ctx.filesDir, FILE)
            val tmp = File(ctx.filesDir, "$FILE.tmp")
            tmp.writeText(gson.toJson(Store(list)))
            tmp.renameTo(f)
        } catch (_: Exception) {
        }
    }

    fun add(ctx: Context, text: String) { if (text.isNotBlank()) save(ctx, _items.value + TodoItem(text = text.trim())) }
    fun update(ctx: Context, id: String, text: String) = save(ctx, _items.value.map { if (it.id == id) it.copy(text = text.trim()) else it }.filter { it.text.isNotBlank() })
    fun toggle(ctx: Context, id: String) = save(ctx, _items.value.map { if (it.id == id) it.copy(done = !it.done) else it })
    fun delete(ctx: Context, id: String) = save(ctx, _items.value.filterNot { it.id == id })
    fun clearDone(ctx: Context) = save(ctx, _items.value.filterNot { it.done })
    fun move(ctx: Context, id: String, delta: Int) {
        val l = _items.value.toMutableList()
        val i = l.indexOfFirst { it.id == id }
        val j = i + delta
        if (i < 0 || j !in l.indices) return
        l.add(j, l.removeAt(i))
        save(ctx, l)
    }
}
