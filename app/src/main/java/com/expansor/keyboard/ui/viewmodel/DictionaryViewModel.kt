package com.expansor.keyboard.ui.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import com.expansor.keyboard.ExpansorApp
import com.expansor.keyboard.core.store.PersonalDictionaryRepository
import kotlinx.coroutines.flow.StateFlow

/**
 * Personal dictionary.
 *
 * The words are shown exactly as the repository stores them (lower-case, de-duplicated) and
 * never leave the device: the app has no internet permission at all.
 */
class DictionaryViewModel(app: Application) : AndroidViewModel(app) {

    private val repository: PersonalDictionaryRepository =
        (app as ExpansorApp).container.personalDictionary

    val words: StateFlow<Set<String>> = repository.words

    /** Returns false when the text is not usable as a dictionary word. */
    fun add(word: String): Boolean = repository.add(word)

    fun remove(word: String) {
        repository.remove(word)
    }
}
