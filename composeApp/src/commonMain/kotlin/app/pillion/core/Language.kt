package app.pillion.core

import androidx.compose.runtime.mutableStateOf

/** Shared by Compose, foreground services and the JPEG renderers. */
internal object Language {
    private val selected = mutableStateOf(false)
    private var persist: (Boolean) -> Unit = {}
    val greek get() = selected.value
    fun initialize(isGreek: Boolean, save: (Boolean) -> Unit) {
        persist = save
        selected.value = isGreek
    }
    fun select(isGreek: Boolean) {
        selected.value = isGreek
        persist(isGreek)
    }
}

internal fun tr(english: String, greek: String): String = if (Language.greek) greek else english
