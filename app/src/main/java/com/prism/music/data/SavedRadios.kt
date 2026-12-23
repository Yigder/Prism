package com.prism.music.data

import android.content.Context
import com.prism.music.data.foryou.RadioRecipe
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray

/** A built radio the listener chose to keep (F17): its name and recipe, shown on Home's Radios row and in Library. */
@Serializable
data class SavedRadio(val id: String, val name: String, val recipe: RadioRecipe, val at: Long)

/**
 * The saved radios, kept on the phone ("saved_radios" prefs), newest first, and in backups with the library. Not synced.
 * A list that can't be read is put aside (never overwritten); one entry that can't is left out on its own.
 */
class SavedRadios(context: Context) {
    private val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true }
    private val items_ = MutableStateFlow(read())
    val items: StateFlow<List<SavedRadio>> = items_

    private fun read(): List<SavedRadio> {
        val text = runCatching { prefs.getString(LIST, null) }.getOrNull() ?: return emptyList()
        val array = runCatching { json.parseToJsonElement(text).jsonArray }.getOrNull() ?: run {
            prefs.edit().putString(DAMAGED, text).apply()
            return emptyList()
        }
        return array.mapNotNull { e -> runCatching { json.decodeFromJsonElement(SavedRadio.serializer(), e) }.getOrNull() }
            .filter { it.recipe.picks.isNotEmpty() }
    }

    /** Keeps [recipe] as [name]; the same recipe kept again moves to the front, keeping its name unless given one. */
    fun save(recipe: RadioRecipe, name: String = "", now: Long = System.currentTimeMillis()): SavedRadio {
        val old = items_.value.firstOrNull { it.recipe == recipe }
        val kept = SavedRadio(old?.id ?: "r$now", name.trim().ifBlank { old?.name ?: defaultName(recipe) }, recipe, now)
        write((listOf(kept) + items_.value.filter { it.id != kept.id }).take(KEEP))
        return kept
    }

    fun rename(id: String, name: String) {
        val clean = name.trim()
        if (clean.isEmpty()) return
        write(items_.value.map { if (it.id == id) it.copy(name = clean) else it })
    }

    fun remove(id: String) = write(items_.value.filter { it.id != id })

    private fun write(next: List<SavedRadio>) {
        prefs.edit().putString(LIST, json.encodeToString(kotlinx.serialization.builtins.ListSerializer(SavedRadio.serializer()), next)).apply()
        items_.value = next
    }

    companion object {
        const val PREFS = "saved_radios"
        private const val LIST = "list"
        private const val DAMAGED = "damaged"
        private const val KEEP = 30

        /** The picks' names, the first two of them. */
        fun defaultName(recipe: RadioRecipe): String = recipe.picks.take(2).joinToString(", ") { it.title }
    }
}
