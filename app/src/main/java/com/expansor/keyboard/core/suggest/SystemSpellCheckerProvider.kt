package com.expansor.keyboard.core.suggest

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.view.textservice.SentenceSuggestionsInfo
import android.view.textservice.SpellCheckerSession
import android.view.textservice.SuggestionsInfo
import android.view.textservice.TextInfo
import android.view.textservice.TextServicesManager
import com.expansor.keyboard.core.model.Language
import com.expansor.keyboard.core.model.Settings
import java.util.Locale

/**
 * Asynchronous access to the spell checker that ships with Android
 * (`TextServicesManager.newSpellCheckerSession`).
 *
 * What this is: whatever spell-checking service the *device* currently has selected — often the
 * AOSP `SpellCheckerService`, sometimes the one installed by a keyboard or a language pack. It is
 * a plain dictionary lookup that returns a handful of candidate words.
 *
 * What this is **not**: Gboard's suggestion engine. It knows nothing about the user's typing
 * history, has no personal learning, no next-word prediction and no latency budget tuned for a
 * keyboard. That is why it is a *supplement* to [EngineSuggestionProvider] — never a
 * replacement, never on the critical path, and never used when it would slow a keystroke down.
 *
 * Guarantees:
 * * every call delivers **exactly one** result callback;
 * * results arrive on the thread that services the session (a background/service handler),
 *   never synchronously inside the call;
 * * a hard timeout (250 ms by default) answers with an empty list and cancels the request;
 * * a newer request settles the previous one with an empty list, and a late answer from the
 *   service for a stale generation is discarded;
 * * unavailable service, secure fields, `settings.systemSpellChecker = false`, exceptions — all
 *   degrade silently to "no suggestions".
 *
 * The Android dependency sits behind [SpellService] and [TimeoutScheduler] so the generation,
 * timeout and cancellation logic is unit-tested on the JVM with fakes.
 */
class SystemSpellCheckerProvider internal constructor(
    private val service: SpellService,
    private val scheduler: TimeoutScheduler,
    private val ownsService: Boolean,
    private val defaultTimeoutMs: Long
) {

    constructor(context: Context) : this(
        service = AndroidSpellService(context.applicationContext),
        scheduler = HandlerTimeoutScheduler(),
        ownsService = true,
        defaultTimeoutMs = DEFAULT_TIMEOUT_MS
    )

    private var generation = 0L
    private var pending: Pending? = null
    private var closed = false

    private class Pending(
        val generation: Long,
        val onResult: (List<String>) -> Unit,
        val cancelTimeout: () -> Unit
    )

    /** True when a system spell checker exists and is enabled. Cheap; safe to call often. */
    fun isAvailable(): Boolean {
        if (closed) return false
        return try {
            service.isAvailable()
        } catch (_: Throwable) {
            false
        }
    }

    /**
     * Asks the system spell checker for candidates for [word].
     *
     * [onResult] is always invoked, exactly once, with an empty list when the service is
     * unavailable, late, or fails.
     */
    fun requestSuggestions(
        word: String,
        locale: Locale,
        timeoutMs: Long = defaultTimeoutMs,
        onResult: (List<String>) -> Unit
    ) {
        if (closed || word.isEmpty() || !isAvailable()) {
            deliver(onResult, NO_WORDS)
            return
        }
        // Whatever was in flight is answered now; the answer for the new request is authoritative.
        settlePending(NO_WORDS)

        val current = ++generation
        val cancelTimeout = scheduler.postDelayed(timeoutMs) { onTimeout(current) }
        pending = Pending(current, onResult, cancelTimeout)
        try {
            service.request(word, locale, SUGGESTIONS_LIMIT, current) { resultGeneration, words ->
                onServiceResult(resultGeneration, words)
            }
        } catch (_: Throwable) {
            // A broken spell checker must never break typing.
            if (pending?.generation == current) settlePending(NO_WORDS)
        }
    }

    /**
     * Same as [requestSuggestions], but honours the request's own guards: no secure fields and no
     * call at all when the user turned the system spell checker off.
     */
    fun requestFor(request: SuggestionRequest, onResult: (List<String>) -> Unit) {
        val settings: Settings = request.settings
        if (request.secureField || !settings.systemSpellChecker) {
            deliver(onResult, NO_WORDS)
            return
        }
        requestSuggestions(request.currentWord, localeOf(request.language), defaultTimeoutMs, onResult)
    }

    /** Cancels anything in flight and releases the session. Safe to call twice. */
    fun close() {
        if (closed) return
        closed = true
        settlePending(NO_WORDS)
        if (ownsService) {
            try {
                service.shutdown()
            } catch (_: Throwable) {
                // Nothing left to do: the process is going away.
            }
        }
    }

    // --------------------------------------------------------------- internals

    private fun onServiceResult(resultGeneration: Long, words: List<String>) {
        val inFlight = pending ?: return
        if (inFlight.generation != resultGeneration) return // stale answer: drop it
        settlePending(words)
    }

    private fun onTimeout(resultGeneration: Long) {
        val inFlight = pending ?: return
        if (inFlight.generation != resultGeneration) return
        try {
            service.cancelPending()
        } catch (_: Throwable) {
            // Ignore: the timeout answer is the same either way.
        }
        settlePending(NO_WORDS)
    }

    private fun settlePending(result: List<String>) {
        val inFlight = pending ?: return
        pending = null
        try {
            inFlight.cancelTimeout()
        } catch (_: Throwable) {
            // Ignore.
        }
        deliver(inFlight.onResult, result)
    }

    private fun deliver(callback: (List<String>) -> Unit, result: List<String>) {
        try {
            callback(result)
        } catch (_: Throwable) {
            // A throwing UI callback must not take the typing session down.
        }
    }

    private fun localeOf(language: Language): Locale =
        Locale.forLanguageTag(language.tag.replace('_', '-'))

    companion object {
        const val DEFAULT_TIMEOUT_MS = 250L
        const val SUGGESTIONS_LIMIT = 3

        private val NO_WORDS: List<String> = emptyList()

        /** Builds a provider over explicit seams; used by the unit tests. */
        fun withSeams(
            service: SpellService,
            scheduler: TimeoutScheduler,
            timeoutMs: Long = DEFAULT_TIMEOUT_MS
        ): SystemSpellCheckerProvider =
            SystemSpellCheckerProvider(service, scheduler, ownsService = true, defaultTimeoutMs = timeoutMs)
    }
}

/**
 * Minimal seam over `SpellCheckerSession`.
 *
 * The real implementation lives at the bottom of this file; tests use a fake that answers
 * whenever they want, including "never".
 */
interface SpellService {

    /** Whether a session can be created at all. */
    fun isAvailable(): Boolean

    /**
     * Starts a request. The service invokes [onResult] at most once, possibly long after [request]
     * returned, passing back the [generation] it was given.
     */
    fun request(
        word: String,
        locale: Locale,
        limit: Int,
        generation: Long,
        onResult: (Long, List<String>) -> Unit
    )

    /** Best-effort cancellation of the request in flight. */
    fun cancelPending()

    fun shutdown()
}

/** Timer seam so the timeout logic can be driven by hand in tests. */
interface TimeoutScheduler {
    /** Runs [action] after [delayMs]; the returned function cancels it. */
    fun postDelayed(delayMs: Long, action: () -> Unit): () -> Unit
}

/** Real [TimeoutScheduler]: a handler on the main looper (no thread is created). */
internal class HandlerTimeoutScheduler(
    private val handler: Handler = Handler(Looper.getMainLooper())
) : TimeoutScheduler {
    override fun postDelayed(delayMs: Long, action: () -> Unit): () -> Unit {
        val runnable = Runnable { action() }
        handler.postDelayed(runnable, delayMs)
        return { handler.removeCallbacks(runnable) }
    }
}

/**
 * Real [SpellService]: one `SpellCheckerSession` per locale, created lazily, all callbacks
 * delivered on the thread that created the session.
 */
internal class AndroidSpellService(private val context: Context) : SpellService {

    private val manager: TextServicesManager? =
        context.getSystemService(Context.TEXT_SERVICES_MANAGER_SERVICE) as? TextServicesManager

    private val sessions = HashMap<Locale, SpellCheckerSession?>(2)
    private var listener: ((Long, List<String>) -> Unit)? = null
    private var inFlightGeneration = NO_GENERATION

    override fun isAvailable(): Boolean {
        val services = manager ?: return false
        return try {
            services.isSpellCheckerEnabled
        } catch (_: Throwable) {
            true
        }
    }

    override fun request(
        word: String,
        locale: Locale,
        limit: Int,
        generation: Long,
        onResult: (Long, List<String>) -> Unit
    ) {
        val session = sessionFor(locale) ?: run {
            onResult(generation, emptyList())
            return
        }
        listener = onResult
        inFlightGeneration = generation
        try {
            session.getSentenceSuggestions(arrayOf(TextInfo(word)), limit)
        } catch (_: Throwable) {
            listener = null
            inFlightGeneration = NO_GENERATION
            onResult(generation, emptyList())
        }
    }

    override fun cancelPending() {
        listener = null
        inFlightGeneration = NO_GENERATION
        for (session in sessions.values) {
            try {
                session?.cancel()
            } catch (_: Throwable) {
                // Ignore: the answer is discarded anyway.
            }
        }
    }

    override fun shutdown() {
        listener = null
        for (session in sessions.values) {
            try {
                session?.close()
            } catch (_: Throwable) {
                // Ignore.
            }
        }
        sessions.clear()
    }

    private fun sessionFor(locale: Locale): SpellCheckerSession? {
        sessions[locale]?.let { existing ->
            if (existing.isSessionDisconnected) {
                sessions.remove(locale)
            } else {
                return existing
            }
        }
        val services = manager ?: return null
        val callback = object : SpellCheckerSession.SpellCheckerSessionListener {
            override fun onGetSuggestions(results: Array<out SuggestionsInfo>?) {
                deliver(results?.firstOrNull()?.let(::wordsOf) ?: emptyList())
            }

            override fun onGetSentenceSuggestions(results: Array<out SentenceSuggestionsInfo>?) {
                val first = results?.firstOrNull()
                val info = if (first != null && first.suggestionsCount > 0) {
                    first.getSuggestionsInfoAt(0)
                } else {
                    null
                }
                deliver(info?.let(::wordsOf) ?: emptyList())
            }
        }
        val created = try {
            services.newSpellCheckerSession(null, locale, callback, true)
        } catch (_: Throwable) {
            null
        }
        sessions[locale] = created
        return created
    }

    private fun wordsOf(info: SuggestionsInfo): List<String> {
        val count = info.suggestionsCount
        if (count <= 0) return emptyList()
        val out = ArrayList<String>(count)
        val attributes = info.suggestionsAttributes
        // Some services answer "this word is correct" with the word itself and no suggestions.
        if (attributes and SuggestionsInfo.RESULT_ATTR_IN_THE_DICTIONARY != 0 && count == 1) {
            return emptyList()
        }
        for (i in 0 until count) {
            val word = info.getSuggestionAt(i) ?: continue
            val clean = word.trim()
            if (clean.isEmpty() || clean.startsWith("+")) continue
            out.add(clean)
        }
        return out
    }

    private fun deliver(words: List<String>) {
        val callback = listener ?: return
        val generation = inFlightGeneration
        listener = null
        inFlightGeneration = NO_GENERATION
        if (generation == NO_GENERATION) return
        callback(generation, words)
    }

    private companion object {
        const val NO_GENERATION = -1L
    }
}
