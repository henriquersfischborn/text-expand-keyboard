package com.expansor.keyboard

import android.content.Context
import com.expansor.keyboard.core.clipboard.ClipboardStore
import com.expansor.keyboard.core.emoji.EmojiRepository
import com.expansor.keyboard.core.emoji.EmojiSource
import com.expansor.keyboard.core.lang.LexiconProvider
import com.expansor.keyboard.core.store.CommandRepository
import com.expansor.keyboard.core.store.PersonalDictionaryRepository
import com.expansor.keyboard.core.store.SettingsRepository
import com.expansor.keyboard.core.suggest.AutocorrectEngine
import com.expansor.keyboard.core.suggest.SuggestionProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

/**
 * Manual dependency container (no DI framework: the graph has a handful of objects).
 *
 * One instance per process, created by [ExpansorApp]. Both the IME service and the Compose
 * screens read from it, which is what makes edits in the management app immediately visible in
 * the keyboard — they are literally the same StateFlows.
 */
class AppContainer(context: Context) {

    private val appContext: Context = context.applicationContext

    /** Long-lived scope for storage and engine work; never used for UI. */
    val appScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    val settings: SettingsRepository by lazy { SettingsRepository(appContext, appScope) }

    val commands: CommandRepository by lazy { CommandRepository(appContext, appScope) }

    val personalDictionary: PersonalDictionaryRepository by lazy {
        PersonalDictionaryRepository(appContext, appScope)
    }

    /** Word knowledge (pt-BR + English), loaded from APK assets on first use. */
    val lexicon: LexiconProvider by lazy { LexiconProvider(appContext, appScope, personalDictionary) }

    /** Suggestions shown in the strip. */
    val suggestionEngine: SuggestionProvider by lazy {
        SuggestionProviderFactory.create(lexicon, personalDictionary)
    }

    /** Autocorrect policy applied when a word is committed. */
    val autocorrectEngine: AutocorrectEngine by lazy {
        AutocorrectEngineFactory.create(lexicon, personalDictionary) { settings.current.commandPrefix }
    }

    /** Optional supplement: the device's own spell checker (official TextServicesManager API). */
    val spellChecker: SpellCheckerHolder by lazy { SpellCheckerHolder(appContext) }

    /** Clipboard history (in memory only). */
    val clipboardStore: ClipboardStore by lazy { ClipboardStore(appContext) }

    /** Emoji catalogue and recents, loaded from `assets/emoji/emojis.json` on first use. */
    val emojiRepository: EmojiRepository by lazy {
        EmojiRepository(EmojiSource.fromAssets(appContext), appScope)
    }
}
