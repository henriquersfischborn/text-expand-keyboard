# QA review — Expansor IME

> **Nota de leitura (coordenação, posterior a este relatório).** O que foi corrigido desta revisão e o que ficou aberto está no adendo ao fim de [`../AUDIT_REPORT.md`](../AUDIT_REPORT.md) e em [`../TEST_REPORT.md`](../TEST_REPORT.md) §7. O texto abaixo foi preservado como foi escrito pelo revisor.

Scope: production sources under `app/src/main/java/com/expansor/keyboard/`, the 18 JVM test
classes under `app/src/test`, and `app/src/androidTest/java/com/expansor/keyboard/e2e/`.
Review only: no file other than this one was touched, no build/adb/emulator command was run.

Verified starting point (given): 225 JVM tests green, 13 instrumented tests green
(`TesteDePontaAPontaDoTeclado`, API 35).

Severity here means *risk to the person holding the phone*, not code style.

---

## 1. Highest-risk behaviours with **no** automated test

Ordered by how badly they can hurt the user. Each row names where the risk lives and what the
user actually sees.

### 1.1 BLOCKER — Shift / caps-lock does not redraw the keys, and the two shift states can disagree

* `VistaDoTeclado.definirShift` only calls `invalidate()` + `keyTouchHelper.invalidateRoot()` —
  `VistaDoTeclado.kt:174-181`. The labels were baked into `DefinicaoDeTecla.label` when the layout was built
  (`LayoutsDoTeclado.kt:96-106`) and `onDraw` writes that label verbatim (`VistaDoTeclado.kt:331`).
  Nothing calls `rebuild()` when shift changes, so pressing shift or engaging caps lock leaves
  every key showing the lowercase letter.
* The accessible description is derived from the same label (`VistaDoTeclado.kt:829-830`), so
  TalkBack keeps announcing "Tecla b" while the key types "B".
* The state also desynchronises: `VistaDoTeclado.definirModo` clears its own `shifted`/`capsLock` when
  leaving ALPHA (`VistaDoTeclado.kt:164-172`), but `MotorDeDigitacao` keeps them
  (`MotorDeDigitacao.kt:321-334`) and the only reset method, `resetShift`, has **no production
  caller** (`MotorDeDigitacao.kt:336-342`; grep shows no call site). After caps-lock → `?123` → `ABC`
  the shift icon reads "off" (`VistaDoTeclado.kt:335`, `VistaDoTeclado.kt:832`) while every letter
  still comes out uppercase. Same family: `TecladoExpansor.onSpecial` for `SpecialKey.ALPHA` and the
  symbol pages (`TecladoExpansor.kt:424-432`) changes the view without telling the engine.
* No test asserts *what the keys look like* or that view and engine agree. The only shift test in
  the E2E suite is vacuous (see §2).

### 1.2 BLOCKER — Backspace auto-repeat is unbounded and can run away

* The repeat is a self-rescheduling `Runnable` posted every 55 ms after a 420 ms delay
  (`VistaDoTeclado.kt:443-456`, constants at `VistaDoTeclado.kt:876-877`). It stops only on
  `ACTION_UP`/`ACTION_POINTER_UP` (`VistaDoTeclado.kt:522-527`), on `ACTION_CANCEL`
  (`VistaDoTeclado.kt:416-419`) or when the finger leaves the key by more than 0.55 × key height
  (`VistaDoTeclado.kt:508-518`). There is no iteration cap, no re-entrancy guard, and
  `clearPresses()` (`VistaDoTeclado.kt:659-670`) is only reached from those three paths.
* Any lost UP (panel opening, the target app showing a dialog, the IME view being torn down
  without a cancel) keeps deleting one character every 55 ms until the process dies. The user
  sees their text vanish with no key pressed. There is no test of the repeat at all — not one
  unit test (the logic lives in the View) and the E2E only taps backspace once
  (`TesteDePontaAPontaDoTeclado.kt:84-91`).

### 1.3 HIGH — The space bar can silently eat the space (drag, long-press, and boundary)

* Drag-to-move: `VistaDoTeclado.handleMove` flips to `cursorMode` after 14 dp of lateral drift
  (`VistaDoTeclado.kt:485-504`, `VistaDoTeclado.kt:878-879`) and `resolvePointerUp` then returns
  without inserting anything (`VistaDoTeclado.kt:554-558`). A slow, slightly drifting tap therefore
  deletes nothing and inserts nothing — from the user's side the space key just did not work.
* The caret movement itself is `Engine.moveCursor` → `KEYCODE_DPAD_LEFT/RIGHT`
  (`MotorDeDigitacao.kt:362-376`, `SessaoDeEntradaAndroid.kt:104-112`). The engine ignores the result of
  `sendKeyEvent`, and `moveCursor` returns `true` as long as there is text in that direction, so in
  any app that does not handle DPAD keys (web views, several Compose fields) the drag does
  *nothing* while the space is still suppressed.
* Long-press for language: `VistaDoTeclado.fireLongPress` marks the pointer cancelled and emits
  `SpecialKey.LANGUAGE` (`VistaDoTeclado.kt:605-619`); `TecladoExpansor.toggleLanguage` **persists** the
  new language to DataStore (`TecladoExpansor.kt:766-773`). An accidental long press permanently
  flips the whole keyboard to English; the only feedback is the 30 dp space label
  (`TecladoExpansor.kt:349-354`).
* `TecladoExpansor.onCursorMove` (`TecladoExpansor.kt:447-455`) and the whole `handleMove` path have zero
  test coverage.

### 1.4 HIGH — A command typed in mixed case shows its chip and then refuses to expand

* `CommandTokenDetector` deliberately returns the trigger **in the original case**
  (`CommandMatcher.kt:24-25`), and `CommandIndex.exact` is case-insensitive
  (`CommandMatcher.kt:105-106`), so `/BomDia` + space produces a confirmation chip (or, with
  `CommandActivation.AUTOMATIC`, an immediate attempt).
* `MotorDeDigitacao.expandCommand` then rebuilds the token from `command.trigger` (always lowercase,
  `TriggerValidator.kt:24-38`) and requires the field to end with that exact string
  (`MotorDeDigitacao.kt:444-455`). `/BomDia` fails the check, returns `false`, and
  `TecladoExpansor.onCommandChipClicked` leaves the pending chip in place with no message
  (`TecladoExpansor.kt:606-623`). The product's flagship feature silently does nothing.
* The ignored `typedTrigger` parameter of `expandCommand` (`MotorDeDigitacao.kt:444-447`) is exactly
  the value that should be passed (the engine already receives it in
  `onCommandChipChanged`, `MotorDeDigitacao.kt:386-387`). No test types a capitalised trigger.

### 1.5 HIGH — Clipboard panel and clipboard store (zero tests)

* `ClipboardPanelView` (`ListPanels.kt:300-350`) and `ClipboardStore`
  (`ClipboardStore.kt:25-89`) have no unit test and no E2E test.
* Concrete failures: on Android 10+ a non-focused app can get a redacted clip, and
  `captureCurrent` returns silently (`ClipboardStore.kt:51-59`) — the panel just opens empty with
  no explanation, which the user reads as "the keyboard lost my copy". Paste is routed through
  `engine.typeSymbol` (`TecladoExpansor.kt:737-740`) with no field guard, and the clear button is a
  hard-coded Portuguese literal (`ListPanels.kt:310`) displayed verbatim in the English UI. The
  20-item cap and the de-duplication (`ClipboardStore.kt:61-69`) are unverified.

### 1.6 HIGH — Commands panel and its "keys belong to the search field" mode (zero tests)

* `CommandPanelView` (`ListPanels.kt:172-297`) implements `DestinoDeTextoDoPainel`; while search is active
  every key press is diverted from the target app (`TecladoExpansor.kt:372-392`, `TecladoExpansor.kt:661-665`).
  While a panel is open the key grid is `GONE` and non-interactive (`TecladoExpansor.kt:703-733`), so
  the *only* way out of search is backspace-to-empty or Enter (`ListPanels.kt:278-294`).
* `moveCursor` returns `false` (`ListPanels.kt:296`), so the space-drag does nothing while the
  panel is open — consistent with §1.3's "space does nothing" complaint.
* Tapping a row calls `insertExpansion`, which is refused outright when
  `editor.expansionsAllowed` is false (`MotorDeDigitacao.kt:484-486`); in a password/URI field the
  panel therefore looks broken instead of disabled. Untested end to end.

### 1.7 HIGH — The Tools panel cannot be reached, and two of its rows are no-ops

* `SpecialKey.TOOLS` is handled (`TecladoExpansor.kt:439`) and described
  (`VistaDoTeclado.kt:847`), but **no layout ever places a TOOLS key** — `LayoutsDoTeclado.kt:59-194`
  contains none, and the toolbar has five buttons, none of them tools (`VistaDaBarraDeFerramentas.kt:42-47`).
  `toolsPanelInstance()` is dead code, so nothing in the app ever shows it.
* If it were reachable, its "Área de transferência" and "Emojis" rows only close the panel
  (`ListPanels.kt:369-370`) — they do not open the clipboard or the emoji grid.
* This is a whole advertised feature with no coverage precisely because it is unreachable.

### 1.8 HIGH — Personal-dictionary learning (zero tests, and one half of it is dead)

* The only production route to teaching a word is tapping the `TYPED_WORD` chip
  (`EngineSuggestionProvider.kt:114-117` → `MotorDeDigitacao.kt:500-517` →
  `TecladoExpansor.onUnknownWordKept` `TecladoExpansor.kt:544-546` → `RepositorioDeDicionarioPessoal.add`
  `RepositorioDeDicionarioPessoal.kt:44-56`). `MotorDeDigitacao.keepTypedWord` has **no caller**
  (`MotorDeDigitacao.kt:565-568`).
* `RepositorioDeDicionarioPessoal` has no unit test at all — the 2..40-char window, the
  whitespace/letter rules and the lowercase normalisation are unverified, and so is the join: does
  the chip really appear on a device, is the word really written, and is the next occurrence
  really left alone. The user-visible failure is the classic one: a name is "taught" and keeps
  being corrected.

### 1.9 HIGH — Backup / restore through SAF (only the codec is tested)

* `BackupService` (`BackupService.kt:44-155`), `BackupViewModel` (`BackupViewModel.kt:42-58`) and
  the SAF wiring in `BackupScreen.kt:70-85`, `BackupScreen.kt:278-290` are untested; the 30 tests
  in `BackupCodecTest` stop at the JSON layer.
* Real failure modes left open: `REPLACE` silently overwrites `primaryLanguage` and
  `onboardingCompleted` along with the rest of `Configuracoes` (`BackupService.kt:122-131`,
  `Configuracoes.kt:66-119`); export opens the stream with mode `"wt"` and never re-reads it
  (`BackupService.kt:55`), so a file the app itself wrote to a cloud provider can come back
  truncated and be reported as `NOT_JSON`; the rollback is best-effort and swallows everything
  (`BackupService.kt:147-155`), so a mid-import failure can leave the *backup's* settings applied
  with the *previous* commands restored.

### 1.10 MEDIUM — Haptics and key sound

* `TecladoExpansor.onPressFeedback` passes the same constant in both branches:
  `if (isFunctionKey) FX_KEYPRESS_STANDARD else FX_KEYPRESS_STANDARD` (`TecladoExpansor.kt:461-464`).
  The function-key sound can never differ from the letter-key sound, whatever `isFunctionKey` is.
* The fallback path ignores the user's strength entirely — `hapticStrength` 1..4 is only honoured
  on devices with amplitude control (`TecladoExpansor.kt:468-480`); everywhere else the code plays
  `HapticFeedbackConstants.KEYBOARD_TAP` regardless. A user who moves the slider and feels no
  change has no way to know why.
* Untestable in automation by nature, which is precisely why it belongs in the manual script.

### 1.11 MEDIUM — Two settings that do nothing

* `Configuracoes.emojiEnabled` (`Configuracoes.kt:106`) is written and read back by the settings screen
  (`SettingsScreen.kt:299-305`) but is never consulted by the IME: the emoji key is placed
  unconditionally (`LayoutsDoTeclado.kt:126`) and `toggleEmojiPanel` has no guard
  (`TecladoExpansor.kt:693-701`). Turning "Emojis" off leaves the emoji key working.
* `Configuracoes.emojiRecentsLimit` (`Configuracoes.kt:107`) is never applied to
  `EmojiRepository.recentsLimit` (`EmojiRepository.kt:104-110`); the only assignment in the
  repository is in its own unit test (`EmojiRepositoryTest.kt:287-297`). The setting is inert.
* No test sits at the wiring level where this class of bug is caught.

### 1.12 MEDIUM — Smart punctuation / double-space is only verified inside the engine

* `MotorDeDigitacao.onPunctuation` (`MotorDeDigitacao.kt:233-259`) and the double-space rule
  (`MotorDeDigitacao.kt:194-212`) are tested for exactly one case each: a comma
  (`TypingEngineTest.kt:264-269`) and a double space (`TypingEngineTest.kt:272-279`).
* The routing decision that decides which characters even reach that rule lives in the IME —
  `TecladoExpansor.isPunctuation` (`TecladoExpansor.kt:394-396`) — and is untested; the character classes
  it accepts differ from `RegrasDeTexto.isClosingPunctuation` (`RegrasDeTexto.kt:113-115`), so "typed
  from the keypad" and "noticed by the rule" are two different alphabets that nothing compares.
  The E2E suite types exactly one punctuation character in total (`@`,
  `TesteDePontaAPontaDoTeclado.kt:112-117`). Nothing checks that the trailing space is *not* added before an
  existing space or a closing mark, which is the half of the rule most likely to produce the
  "why is there a double space" complaint.

Other untested-but-lower-risk areas, for completeness: the Compose management app is entirely
untested — no test references `AtividadePrincipal`, `CommandsViewModel`, `CommandEditViewModel`,
`DictionaryViewModel`, `SettingsViewModel` or `BackupViewModel`, and there is no Compose UI test
dependency in `app/build.gradle.kts`; `VistaDoFormularioDeVariaveis`'s chip/backspace/Enter navigation
(`VistaDoFormularioDeVariaveis.kt:192-231`) is exercised only through one happy-path E2E
(`TesteDePontaAPontaDoTeclado.kt:238-261`); the release variant (`isMinifyEnabled = true`,
`app/build.gradle.kts:60-66`) is never tested, only debug.

---

## 2. Tests that assert less than their name claims

| # | Where | Why it is vacuous or weaker than the name |
|---|---|---|
| 2.1 | `TesteDePontaAPontaDoTeclado.kt:102-109` `shiftProducesUppercase` | The field is empty, so `autoShiftActive()` is already true (`MotorDeDigitacao.kt:344-349`, `RegrasDeTexto.kt:76-79`): `'b'` becomes `B` whether or not the shift key did anything. The tap on shift (`TesteDePontaAPontaDoTeclado.kt:105`) is unobservable — the test would pass with the shift key entirely broken. |
| 2.2 | `TesteDePontaAPontaDoTeclado.kt:189-193` `numericFieldStartsInNumericLayout` | Asserts only that a key described "7" exists. The ALPHA layout has a number row by default (`LayoutsDoTeclado.kt:83`, `Configuracoes.kt:72`), so the assertion holds even if the numeric layout never appeared. Should assert a key that exists *only* in the numeric page (e.g. `×`, `÷` or the `ABC` key, `LayoutsDoTeclado.kt:179-194`). |
| 2.3 | `TesteDePontaAPontaDoTeclado.kt:217-235` `cancellingACommandKeepsTheTypedText` | Nothing is ever cancelled: the test types `/cancelar` and presses backspace once, then asserts `contains("cancelar") || contains("cancel")` (`:234`). `/cancela` satisfies the second alternative, so the assertion passes for almost any outcome. It never checks that the body text `"texto que não deve aparecer"` is absent. |
| 2.4 | `TypingEngineTest.kt:232-242` `autocorrect is skipped for protected words` | Composing is `nasaTESTE` at commit time; the fake autocorrect returns `NONE` for anything but `nao/voce/qasa` (`TypingEngineTest.kt:81-86`), so the policy is never exercised and `assertTrue(text.contains("TESTE"))` is true for any non-deleting path. |
| 2.5 | `TypingEngineTest.kt:396-401` `cursor can be moved with the space bar gesture` | Calls `engine.moveCursor(-2)` directly; the gesture (`VistaDoTeclado.kt:485-504`), the DPAD emission (`SessaoDeEntradaAndroid.kt:104-112`) and the "space is not inserted" decision (`VistaDoTeclado.kt:554-558`) are all bypassed. The name promises gesture coverage that does not exist. |
| 2.6 | `KeyboardGeometryTest.kt:42-56` | Re-implements `VistaDoTeclado.computeGeometry` in the test instead of driving the view, so the arithmetic cannot catch a change in the real renderer at `VistaDoTeclado.kt:209-231`; every assertion compares the copy with itself. |
| 2.7 | `PolicyRealAssetTest.kt:42-46`, `RealAssetSmokeTest.kt:38-42` | Both `return` (pass) with only a `println` when the assets are not visible from the working directory. On CI both report green while asserting nothing, and `TEST_REPORT.md:52-53` counts them as coverage of the real assets. |
| 2.8 | `TesteDePontaAPontaDoTeclado.kt:141-162` `emojiPanelInsertsAnEmoji` | "The emoji grid published no accessible cells" is satisfied by *any* `android.widget.Button` with a description — the keys publish that class too (`VistaDoTeclado.kt:743`) — and the outcome is asserted only as "non-empty text containing a surrogate pair" (`:156-161`). It never checks that the tapped cell's own glyph arrived. |
| 2.9 | `TesteDeAcessibilidade.kt:25-154` | Three `@Test` methods, zero assertions by design (`:20`); reported as "1" in `TEST_REPORT.md:14` and as "não faz asserções" at `:14`, but its two extra tests (`tapRegionProbe`, `clickPathProbe`) silently drive the device and change the IME selection (`TesteDeAcessibilidade.kt:72-74`, `:100-102`), so running the androidTest task leaves the device on Expansor with random taps. |
| 2.10 | `LexiconBenchmarkTest.kt:79-83` | The only assertion is a 20 ms average-latency ceiling measured on the build machine; the rest is printed (`:44-48`, `:68`, `:78`). It is a benchmark in a green/red slot, so a loaded CI box turns it into a flaky failure that says nothing about the phone. |

---

## 3. Flakiness and hidden device-state dependence in the E2E file

| # | Where | Problem |
|---|---|---|
| 3.1 | `TesteDePontaAPontaDoTeclado.kt:294-299` `tapCommandChip` | Clicks a screen coordinate computed as `window.top + 15 dp`, with the 30 dp strip height **hard-coded** (duplicating `STRIP_HEIGHT_DP`, `TecladoExpansor.kt:863`). If the strip constant changes, or if `showSuggestionStrip` is off (`TecladoExpansor.kt:317-320`), the click lands on the toolbar and opens the management app instead. |
| 3.2 | `TesteDePontaAPontaDoTeclado.kt:443-450` `awaitLexiconReady` | The deadline is 8 s and **never fails**: on a cold device (first asset load, slow storage) the test proceeds without the lexicon and `autocorrectRestoresAccents` fails with "expected 'não'". A silent timeout is the most expensive kind of flake. |
| 3.3 | `TesteDePontaAPontaDoTeclado.kt:69-72` `tearDown` | Hard-codes Gboard's component. On a device without Gboard the shell command fails silently, so the next run starts from an arbitrary IME and `awaitImeSelected` (`:311-322`) is the only thing standing between the suite and a lost keystroke. |
| 3.4 | `TesteDePontaAPontaDoTeclado.kt:55-60` `setUp` | `wakeUp()` + `input keyevent 82` does not unlock a device with a PIN/pattern, and nothing forces a known orientation (`setOrientationNatural`/`setRotation` are absent), so a leftover rotation from a previous session changes every coordinate the suite uses. |
| 3.5 | `TesteDePontaAPontaDoTeclado.kt:51` | `imeComponent` is the literal string `com.expansor.keyboard.debug/...`; it silently depends on `applicationIdSuffix = ".debug"` (`app/build.gradle.kts:53`). |
| 3.6 | `TesteDePontaAPontaDoTeclado.kt:63-65` `setUp` | The suite writes the **real** `Configuracoes()` and deletes the tester's commands in the app's own storage. `onboardingCompleted` is reset to `false` (`Configuracoes.kt:118`), so a device used for manual validation is left in a different state after every run — and the tests are not isolated from whatever the manual script left behind. |
| 3.7 | `TesteDePontaAPontaDoTeclado.kt:301-308` `launchHarness` | The `device.wait(Until.hasObject(...), 5_000)` result is discarded; if the activity did not come up the failure surfaces later as "expected at least 1 text fields, found 0" (`:374`). |
| 3.8 | `TesteDePontaAPontaDoTeclado.kt:399-409` `typeText` | Retries a key exactly once when its length did not change, with a 150 ms sleep, and never asserts that the retry landed. A swallowed key on a slow device becomes a wrong-text assertion far from the cause. |
| 3.9 | `TesteDePontaAPontaDoTeclado.kt:373-377` `focusField` | Selects the field by index into `device.findObjects(By.clazz("android.widget.EditText"))`, assuming the returned order equals creation order in `AtividadeDeTesteDeDigitacao.kt:38-72`. UiAutomator makes no such guarantee. |
| 3.10 | `TesteDePontaAPontaDoTeclado.kt:120-136` `longPressExposesTheAccentChoices` | Reproduces the press with `shell("input swipe ... 1600")` on a background thread and asserts only that the `ã` node appeared. The UP event may be processed after the assertion, and `press.join()` only waits for the `input` process, not for the keyboard to settle — the next test can start with the popup still open. |
| 3.11 | `TesteDePontaAPontaDoTeclado.kt:434-441` `tap` | Falls back to `By.text(description)`; a panel row or chip whose label happens to equal a key description will be tapped instead of the key. |
| 3.12 | `TesteDePontaAPontaDoTeclado.kt:379-392` `fieldText` | Returns `""` when `AtividadeDeTesteDeDigitacao.instance` is null (harness recreated or killed), so the failure message blames the assertion instead of the lost activity. |

---

## 4. The exact tests I would add (top 5 gaps)

**T1 — `shiftAndCapsRedrawTheKeysAndAgreeWithTheEngine`** (instrumented, `TesteDePontaAPontaDoTeclado`)
Scenario: focus the plain field, type `a` (so auto-capitalisation is spent), then read the key
descriptions from `TecladoExpansor.instanceForTests.keyboardViewForTests().keyDescriptions()`.
Steps: (1) tap shift, read again; (2) tap shift twice more to reach caps lock, read again; (3)
switch to `?123` and back to `ABC`, read again and type `a`.
Assertions: after step 1 the description of the `b` key reports `B`; after step 2 it reports `B`
and the field receives `AB` for two taps; after step 3 the field receives a **lowercase** `a`
and the shift description is the plain one — i.e. engine and view never disagree. This is the
test that would have caught §1.1 and the `resetShift` dead code.

**T2 — `holdingBackspaceRepeatsThenStopsOnRelease`** (instrumented, `TesteDePontaAPontaDoTeclado`)
Scenario: fill the plain field with 60 characters, press and hold backspace with `input swipe` at
the key centre for 1500 ms (the technique already used at `TesteDePontaAPontaDoTeclado.kt:128-131`), release,
record the length, wait 600 ms, record again.
Assertions: the length dropped by more than 4 (repeat really fired); the two post-release lengths
are equal (the runnable stops on UP); and a second case — press, hold for 900 ms, then tap a
toolbar button to open a panel before releasing — ends with the length stable afterwards
(`clearPresses` on `interactive = false`). This is the only way to catch §1.2 without a device
crash.

**T3 — `spaceBarGestureMatrix`** (instrumented, `TesteDePontaAPontaDoTeclado`; plus a JVM case for the
decision table)
Scenario, all starting from `oi` in the plain field: (a) short tap → `Oi `; (b) press, drift 30 dp
right, release → the caret moved and **no** space was inserted; (c) press, hold 1200 ms, release →
`Configuracoes.primaryLanguage` flipped to `EN` and no space was inserted; (d) with
`settings.spaceCursorMove = false`, the same drift as (b) → a space **is** inserted and the caret
did not move (the setting is honoured).
Assertions: the four outcomes above, plus the space label text changing to the English pair in
(c) and persisting nothing else. This pins down §1.3 and makes the "space did nothing" bug
reproducible.

**T4 — `commandTriggerTypedInCapitalLettersStillExpands`** (JVM, `TypingEngineTest`)
Scenario: harness with `Configuracoes(autoCapitalize = false)` and a command `bomdia`; type `/` then
`BomDia` with the caps-lock path (`onShiftTapped` twice), commit with `onSpace` under
`CommandActivation.CONFIRM`, then call `expandCommand` the way `TecladoExpansor` does.
Assertions: `onCommandChipChanged` fired with `bomdia`; `expandCommand` returns `true`; the field
contains the command body and no `/` token; and the same case under `AUTOMATIC` activation
expands on the space without leaving a stray `/BomDia`. Cheap, and it closes §1.4.

**T5 — `clipboardPanelPastesAndSurvivesADeniedRead`** (JVM `ClipboardStoreTest` + instrumented
`TesteDePontaAPontaDoTeclado`)
JVM part: a fake `ClipboardManager`-shaped double drives `captureCurrent`/`add`: assert the
newest entry is first, the same text is not duplicated, the list caps at 20
(`ClipboardStore.kt:61-69`, `:86`), a 5000-character clip is dropped (`:57`), and a throwing
clipboard leaves the list unchanged. Instrumented part: copy `"texto de teste"` via
`ClipboardManager`, open the clipboard panel from the toolbar, tap the row, assert the field
contains exactly that text and the panel closed; then re-open and tap the clear button and assert
the empty-message row appears. Closes §1.5 and finally exercises
`PanelEvent.InsertText` (`TecladoExpansor.kt:735-740`).

Runner-up worth adding cheaply: `toolsPanelIsReachable` (it is not — §1.7) and a JVM test that
asserts every `Configuracoes` field is read somewhere outside `RepositorioDeConfiguracoes`, which would have
caught `emojiEnabled`/`emojiRecentsLimit` being inert (§1.11).

---

## 5. Verdict

**The suite is adequate for the typing core and for nothing else.**

What is genuinely covered, and covered well: the composing/commit state machine, autocorrect at
commit, undo of a correction, command token detection and expansion (engine level), the
dictionary/lexicon pipeline against the real assets, and the emoji repository. The 13 E2E tests
do drive the real IME through real key nodes and read a real `EditText`, and four of the seven
real defects listed in `TEST_REPORT.md:93-101` are exactly the class of bug this suite now
catches. That is a serious foundation, not a checkbox.

What is not covered is everything the user *touches* rather than every word the engine
*computes*: shift/caps has no visual assertion and is currently broken (§1.1), the backspace
repeat can run away with no test (§1.2), the space bar's three gestures are untested and one of
them silently swallows the space (§1.3), the panels are untested (and one of them is unreachable
and two of its rows are no-ops, §1.5-1.7), backup/restore stops at the JSON layer (§1.9), and the
whole management app has zero tests. Three of the findings above (§1.1, §1.4, §1.7) are product
defects that a green suite actively hides, because the tests around them are the vacuous ones in
§2.

Recommendation: **ship to a phone as a closed beta, gated on the manual script, but do not call
this "shippable" to a general user until §1.1, §1.2, §1.4 and §1.7 are fixed.** The written
manual script is not a substitute for T1-T5, but it is a fair substitute for the remaining gaps
*if* it is expanded to cover, explicitly and in this order: (1) shift and caps lock — do the key
labels change, does the icon agree with what gets typed, does it stay correct after visiting
`?123`; (2) hold backspace on a long paragraph and confirm deletion stops the instant the finger
lifts; (3) the space bar — short tap, slow drifting tap, long press — and confirm which of the
three inserted the space; (4) every panel that the toolbar advertises, opened, used and closed,
in both UI languages (the hard-coded `Limpar` in `ListPanels.kt:310` will show up here); (5) a
command typed with caps lock on; (6) a backup exported to a cloud provider, then imported on a
second install with `REPLACE`, checking that the keyboard language and the command list are what
the file says. Items 7-10 of the existing script (`TEST_REPORT.md:133-139`) already cover the
gestures at a coarse level; they need to become the pass/fail table above.
