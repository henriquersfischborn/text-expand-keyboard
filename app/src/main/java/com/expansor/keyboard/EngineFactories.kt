package com.expansor.keyboard

import android.content.Context
import com.expansor.keyboard.core.lang.LexiconProvider
import com.expansor.keyboard.core.store.PersonalDictionaryRepository
import com.expansor.keyboard.core.suggest.AutocorrectEngine
import com.expansor.keyboard.core.suggest.EngineSuggestionProvider
import com.expansor.keyboard.core.suggest.PolicyAutocorrectEngine
import com.expansor.keyboard.core.suggest.SuggestionProvider
import com.expansor.keyboard.core.suggest.SystemSpellCheckerProvider

/**
 * Wiring point for the suggestion and autocorrect engines.
 *
 * The engine implementations live in `core/suggest` and are pure Kotlin operating on a
 * `Lexicon`; this file is the only place that knows how to build them, which keeps
 * [AppContainer] free of framework details and makes the engines trivially replaceable in tests.
 */
object SuggestionProviderFactory {
    fun create(
        lexicon: LexiconProvider,
        personal: PersonalDictionaryRepository
    ): SuggestionProvider = EngineSuggestionProvider(
        lexicon = { lexicon.lexicon() },
        personalWords = { personal.words.value }
    )
}

object AutocorrectEngineFactory {
    /**
     * @param commandPrefix provider, not a value: the user can change the prefix in Settings and
     *   this engine is created once per process.
     */
    fun create(
        lexicon: LexiconProvider,
        personal: PersonalDictionaryRepository,
        commandPrefix: () -> String = { "/" }
    ): AutocorrectEngine = PolicyAutocorrectEngine(
        lexicon = { lexicon.lexicon() },
        personalWords = { personal.words.value },
        commandPrefix = commandPrefix
    )
}

/**
 * The optional system spell-checker supplement.
 *
 * Wrapped so that a device without a spell-checker service (or one that fails) degrades to
 * "not available" instead of breaking typing: this is a supplement to the local engine, never a
 * dependency.
 */
class SpellCheckerHolder(context: Context) {
    private val provider: SystemSpellCheckerProvider by lazy { SystemSpellCheckerProvider(context) }

    val isAvailable: Boolean
        get() = runCatching { provider.isAvailable() }.getOrDefault(false)

    fun requestSuggestions(
        word: String,
        locale: java.util.Locale,
        onResult: (List<String>) -> Unit
    ) {
        runCatching { provider.requestSuggestions(word, locale, onResult = onResult) }
    }

    fun close() {
        runCatching { provider.close() }
    }
}
