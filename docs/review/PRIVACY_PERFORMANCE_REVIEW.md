# Revisão de privacidade, segurança e desempenho

> **Nota de leitura (coordenação, posterior a este relatório).** O que foi corrigido desta revisão e o que ficou aberto está no adendo ao fim de [`../AUDIT_REPORT.md`](../AUDIT_REPORT.md) e em [`../TEST_REPORT.md`](../TEST_REPORT.md) §7. O texto abaixo foi preservado como foi escrito pelo revisor.

Escopo auditado: `app/src/main/**` (manifesto, `core/**`, `ime/**`, `ui/**`) e `docs/PRIVACY.md`,
`docs/PERFORMANCE.md`. Revisão de leitura apenas: nada foi executado (sem `adb`, sem emulador, sem
Gradle). Todas as referências são `arquivo:linha` do estado atual da árvore.

Veredito: **as promessas de "offline, sem telemetria, sem histórico de teclas" se sustentam no
código. As promessas de "escrita atômica", "nada lido da área de transferência fora do painel" e
"a faixa não é recalculada a cada tecla" NÃO se sustentam.** Há ainda vazamento de superfície em
campo de senha (UI de painéis e chips) e trabalho de sugestão duplicado por tecla.

---

## 1. BLOCKER

### B1. A escrita em disco não é atômica e duas gravações concorrentes podem corromper o arquivo

`AtomicFiles.writeText` (`core/store/AtomicFiles.kt:22-43`):

* linha 32-37: se o alvo existe, o código **apaga o alvo antes do rename**
  (`if (file.exists() && !file.delete()) { tmp.delete(); return false }`). Isso destrói
  exatamente a propriedade que a função promete no KDoc (linhas 7-13): entre o `delete` e o
  `renameTo` não existe arquivo. Um crash/OOM/kill nesse intervalo perde **todos** os comandos do
  usuário. O `.tmp` que sobra não é recuperado em lugar nenhum (`readText` não olha `.tmp`,
  `AtomicFiles.kt:16-20`), então o dado novo também é perdido.
* linha 30 (`out.fd.sync()`) sincroniza o arquivo, mas **não há `fsync` do diretório** depois do
  rename; em perda de energia o rename pode retroceder (fica o arquivo antigo — tolerável — ou
  nenhum, no caminho acima — não tolerável).
* o nome do temporário é **fixo por alvo** (`"${file.name}.tmp"`, linha 25) e `writeText` não tem
  nenhuma exclusão mútua própria.

Isso importa porque **as duas chamadas do app são disparadas fora de qualquer lock**:

* `RepositorioDeComandos.persist` (`core/store/RepositorioDeComandos.kt:120-123`) →
  `scope.launch { AtomicFiles.writeText(...) }`, e `ContainerDoApp.appScope` é
  `Dispatchers.IO` (`ContainerDoApp.kt:29`), ou seja, **multi-thread sem ordenação**.
* `RepositorioDeDicionarioPessoal.persist` (`core/store/RepositorioDeDicionarioPessoal.kt:77-81`),
  mesmo padrão.

O comentário de `RepositorioDeComandos.kt:33` ("Serializes read-modify-write cycles so two quick edits
cannot lose each other") descreve uma garantia que o código não entrega: o lock cobre o snapshot,
mas a gravação acontece **depois**, fora do lock, em corrotinas independentes. Duas mutações
rápidas (dois toques em "favoritar", dois "add" seguidos, um import seguido de uma edição) podem
(a) escrever simultaneamente no mesmo `commands.json.tmp` → JSON truncado/intercalado, e (b)
terminar fora de ordem → o arquivo final fica com o **snapshot mais antigo**. O `Boolean` de
retorno de `writeText` é descartado nas duas chamadas, então a falha é silenciosa: a UI mostra
"salvo" e o arquivo não mudou.

Correção mínima: um único `Mutex` por arquivo (ou um dispatcher de thread única dedicado a
persistência), escrita executada **dentro** do lock, remoção do `delete()` antes do rename
(rename sobre arquivo existente é atômico no Linux) e checagem do resultado com retry/erro visível.

### B2. O serviço do teclado faz três leituras de disco bloqueantes na main thread ao iniciar

O processo do IME é morto com frequência e cada reinício paga isto antes do primeiro frame:

* `RepositorioDeConfiguracoes` (`core/store/RepositorioDeConfiguracoes.kt:43` e `58-60`): o campo
  `_settings = MutableStateFlow(load())` chama `load()`, que é `runBlocking { dataStore.data.first() }`.
  `runBlocking` na thread que constrói o objeto.
* `RepositorioDeComandos.init` (`core/store/RepositorioDeComandos.kt:36-38` → `load()` `125-126`) →
  `AtomicFiles.readText` → `file.readText` (`core/store/AtomicFiles.kt:16-17`), síncrono.
* `RepositorioDeDicionarioPessoal.init` (`core/store/RepositorioDeDicionarioPessoal.kt:33-35` →
  `83-84`), idem.

Quem dispara isso na main: `TecladoExpansor.onCreate` toca `settings` (`ime/TecladoExpansor.kt:113`) e
constrói `autocorrectEngine`/`suggestionEngine` (`:126-127`), que forçam os `by lazy` de
`ContainerDoApp` (`ContainerDoApp.kt:31,33,35,40,43,48`) — e `ProvedorDeLexico` recebe
`personalDictionary` no construtor, arrastando o terceiro arquivo. `onStartInput` repete o padrão
em `:163` e `:173`. Nenhum `StrictMode` está ligado (grep: zero ocorrências), então isso não
aparece em teste.

Isto contradiz `docs/PERFORMANCE.md:76-78` ("o teclado em si não tem 'abertura'... apenas reaplica
tema e layout"). Reaplicar tema é barato; construir o container não é. Solução: `load()` assíncrono
(`_settings` começa nos defaults e é preenchido pelo coletor que já existe em
`RepositorioDeConfiguracoes.kt:50-56`) e `init` dos repositórios movido para `appScope`.

---

## 2. HIGH

### H1. A área de transferência é lida a cada aparição do teclado, não "só quando o painel abre"

`docs/PRIVACY.md` §1 (tabela) afirma: "Lê a área de transferência? **Só quando você abre o painel
de transferência**". O §5 do mesmo documento já descreve o comportamento real (leitura em
`onStartInputView → startWatching`), ou seja, o documento se contradiz; a §1 é a versão que o
usuário lê.

No código, `TecladoExpansor.onStartInputView` (`ime/TecladoExpansor.kt:200`) chama
`container.clipboardStore.startWatching()`, e `startWatching` (`core/clipboard/ClipboardStore.kt:35-42`)
termina com **`captureCurrent()` na linha 41** — leitura imediata do clip primário, em toda troca de
campo/app, sem ação do usuário. `ClipboardPanelView.onOpen` (`ime/panels/ListPanels.kt:185-189`)
faz o mesmo de novo. Duas consequências além da promessa quebrada:

* `captureCurrent` roda `clip.getItemAt(0)?.coerceToText(context)` (`ClipboardStore.kt:55`) na main
  thread. Se o clip for uma URI (`content://…`), `coerceToText` **abre o provedor de outro app
  sincronicamente** — um binder de terceiro no caminho crítico de exibição do teclado. Um app
  malicioso que ponha uma URI lenta no clip trava o teclado. Isto precisa sair da main thread e
  passar a ser ação explícita.
* O texto coagido é guardado em memória (até 20 itens, até 4.000 caracteres) mesmo quando o usuário
  nunca abriu o painel, e sobrevive a trocas de app até o processo morrer.

### H2. Em campo de senha a UI ainda expõe dados do usuário (chips de comando, painel de comandos, painel de transferência)

A checagem `PerfilDoCampo` é respeitada **na escrita**, mas não na interface:

* `TecladoExpansor.renderStrip` (`ime/TecladoExpansor.kt:558-587`) não consulta `currentProfile` em lugar
  nenhum. Em campo seguro `currentSuggestions` é sempre vazia e `pendingCommand` é nulo, então cai
  em `favoriteCommandSuggestions(s)` (`:575-579`, `:589-597`) e desenha **até três gatilhos de
  comando do usuário acima do campo de senha**. Tocar num chip chama `insertExpansion`, que
  devolve `false` (`core/typing/MotorDeDigitacao.kt:485`), então nada é digitado — mas o gatilho
  (`/cpf`, `/senha`, `/cartao`) fica visível na tela de senha. `docs/PRIVACY.md` §4 promete que em
  campo seguro "o chip nem aparece".
* `SpecialKey.COMMANDS` / `SpecialKey.CLIPBOARD` / `SpecialKey.EMOJI` (`TecladoExpansor.kt:437-439`,
  `:819-825`) não têm nenhuma guarda de campo. Em senha, `CommandPanelView.rebuildBody`
  (`ime/panels/ListPanels.kt:218-265`) renderiza gatilho + nome + **70 caracteres do corpo de cada
  comando** (linha 244) — ou seja, o conteúdo que o usuário cadastrou (que muitas vezes *é* uma
  senha ou dado pessoal) aparece sobre o campo de senha. `ClipboardPanelView` (`:301-350`) mostra o
  histórico de transferência idem. Só a inserção é bloqueada (`insertExpansion`), a exibição não.
* `PanelEvent.InsertText` → `engine.typeSymbol` (`TecladoExpansor.kt:737-740` →
  `core/typing/MotorDeDigitacao.kt:153-164`) **não tem nenhuma checagem de `editor`**. É por aí que o
  painel de transferência cola em campo de senha. Isso é comportamento legítimo de "colar", mas
  significa que `typeSymbol` é o único ponto de entrada de texto sem política de campo; qualquer
  painel novo herda o furo.

### H3. Uma resposta atrasada do corretor do sistema pode pintar sugestões dentro de um campo de senha

`maybeEnrichWithSystemSpellChecker` (`ime/TecladoExpansor.kt:499-523`) valida o campo **no momento do
pedido** (`:503`, via `suggestionsAllowed`), mas o callback assíncrono (`:508-522`) valida apenas a
palavra (`:518`, `engine.composingWord != word`), **não o editor**. Cenário:

1. campo normal, usuário digita `casaa` → pedido em voo (timeout de 250 ms,
   `core/suggest/SystemSpellCheckerProvider.kt:176`);
2. o usuário toca num campo de senha e digita a mesma palavra dentro da janela;
3. a resposta chega, `composingWord == word`, e `currentSuggestions = filtered; renderStrip()`
   (`:519-520`) desenha chips num campo de senha. Um toque em `CURRENT_WORD` chama
   `applySuggestion` → `commitText` (`core/typing/MotorDeDigitacao.kt:503-517`) e **substitui o que o
   usuário digitou no campo de senha**.

A guarda tem de ser "mesma sessão de campo" (id de sessão/`inputType` capturado no pedido), não
"mesma palavra". Nota relacionada: `SystemSpellCheckerProvider.requestFor`
(`:111-118`) já existe com as guardas corretas e **nunca é usado** — o IME duplicou a lógica em
`TecladoExpansor.kt:499-506`, e as duas versões já divergem.

### H4. Sob `IME_FLAG_NO_PERSONALIZED_LEARNING` o texto ainda é entregue a um serviço externo

`PerfilDoCampo.suggestionsAllowed` (`core/input/PerfilDoCampo.kt:34`) **não** considera
`noPersonalizedLearning`; só `learningAllowed` (`:37-38`) considera. Portanto em campo "incógnito"
o teclado continua chamando `TextServicesManager`/`SpellCheckerSession.getSentenceSuggestions`
com a palavra digitada (`core/suggest/SystemSpellCheckerProvider.kt:273`). O serviço é de outro app
(nas ROMs com GMS, um app com acesso à rede); a promessa "não enviamos nada / não alimentamos
mecanismos de aprendizado" (`docs/PRIVACY.md` §4 e §7) fica dependente de uma implementação de
terceiro. Duas ações: (a) `suggestionsAllowed`/o pedido ao corretor do sistema deve excluir
`noPersonalizedLearning`; (b) `docs/PRIVACY.md` §7 deve dizer que o corretor do sistema é um app de
terceiros e pode não ser local, em vez de "a implementação típica roda localmente".

### H5. O motor de sugestão é recalculado a cada tecla — ao contrário do que os documentos afirmam

`docs/PERFORMANCE.md:60-61` afirma: "a faixa de sugestões é atualizada **no commit da palavra**, não
a cada tecla" e §6.1 "não há IO nem alocação no caminho do toque". O caminho real:

`typeCharacter` (`core/typing/MotorDeDigitacao.kt:140-150`) → `afterEdit()` (`:624-627`) →
`refreshContext()` (1 IPC `getTextBeforeCursor(200)`) → `refresh()` (`:381-417`), que **consulta o
motor de sugestão em toda tecla**. A doc da própria classe (`:31-32`) justifica o desenho "decidir
só na palavra" apenas para autocorreção; sugestão não tem essa proteção.

Custo por tecla, tudo na main thread:

* `EngineSuggestionProvider.currentWord` (`core/suggest/EngineSuggestionProvider.kt:89-127`) chama
  `CandidateCollector.collect` **incondicionalmente na linha 107**, mesmo quando a palavra já é
  conhecida (`known == true`, linha 105). No caso comum (usuário digitando palavras reais) paga-se
  a busca difusa inteira do trie para descartar o resultado depois.
* `WordTrie.search` aloca `FloatArray((depthLimit + 2) * stride)` por chamada
  (`core/lang/WordTrie.kt:101`), mais `IntArray`/`FloatArray` por chamada em
  `DictionaryLexicon.suggest` (`core/lang/DictionaryLexicon.kt:46-47`), mais `ArrayList<Candidate>`
  e `sortWith` (`EngineSuggestionProvider.kt:107-108`). Para palavra de ~8 caracteres isso é da
  ordem de 6 KB + listas por busca, e há até duas buscas por tecla (primária + `appendBilingual`,
  `:150-172`).
* Orçamento por chamada é **contagem de nós, não tempo**: `MAX_SEARCH_NODES = 120_000`
  (`core/lang/WordTrie.kt:305`), aplicado em `:122`. Um pior caso patológico pode visitar 120 mil
  nós **na thread de UI**, por tecla, sem deadline.
* `SuggestionCache` (`core/suggest/SuggestionCache.kt`) é indexado pela palavra, então quase nenhuma
  tecla acerta o cache: cada letra nova é uma chave nova.

### H6. Três renders da faixa por tecla, com alocação de lambdas

Por tecla, `renderStrip` (`ime/TecladoExpansor.kt:558`) roda três vezes: via
`onCommandChipChanged` (`:525-528`), via `onSuggestionsChanged` (`:484-488`) e via `syncUndo`
(`:553-556`, chamado por `onText` :391 e por `onSpecial` :444). `VistaDaFaixaDeSugestoes.render`
(`ime/VistaDaFaixaDeSugestoes.kt:59-120`) aloca uma lambda nova por chip
(`chipActions[index] = { … }`, `:82,87,100,105,117`), reescreve `text`, `typeface`
(`Typeface.create` por chip, `:152`), `contentDescription` e background dos três `TextView`
(`:74-77`, `:141-157`) e termina em `invalidate()`. Nada muda entre o render 2 e o 3, então dois
terços desse trabalho é desperdício puro a cada tecla — e `favoriteCommandSuggestions`
(`:589-597`) ainda monta a lista com `Sequence`/`toList` em todo render em que a faixa está vazia
(campos seguros, numéricos, ou sugestões desligadas).

### H7. Prefixo de comando congelado no motor de autocorreção

`ContainerDoApp.autocorrectEngine` (`ContainerDoApp.kt:48-50`) passa
`settings.current.commandPrefix` para `AutocorrectEngineFactory.create`, que o guarda como
parâmetro de construtor (`EngineFactories.kt:30-40`, campo `commandPrefix` de
`PolicyAutocorrectEngine`). O objeto é `by lazy`, criado uma vez. Se o usuário muda o prefixo em
Configurações, o autocorretor continua protegendo o prefixo **antigo**
(`core/suggest/PolicyAutocorrectEngine.kt`, guarda `word.startsWith(prefix)`): tokens com o prefixo
novo passam a ser corrigidos e a palavra pode ser reescrita. O `SuggestionProviderFactory` tem o
mesmo parâmetro e simplesmente **não o usa** (`EngineFactories.kt:19-28`) — divergência silenciosa
entre os dois motores.

### H8. `RepositorioDeDicionarioPessoal.add` faz serialização JSON na main thread

`onUnknownWordKept` (`ime/TecladoExpansor.kt:544-546`) → `add` (`core/store/RepositorioDeDicionarioPessoal.kt:44-56`)
→ dentro do `synchronized` copia o `Set` inteiro (`_words.value + key`, linha 52) e chama
`persist`, que faz `sorted()` + `json.encodeToString` da lista completa (`:77-81`) **na thread
chamadora** (a UI). Só a escrita é diferida. Com algumas centenas de palavras isso ainda é dezenas
de microssegundos sob lock na thread de UI, por palavra aprendida.

---

## 3. MEDIUM

* **M1. Cache de sugestão nunca é invalidado.** `EngineSuggestionProvider.invalidate()`
  (`core/suggest/EngineSuggestionProvider.kt:59-61`) não tem nenhum chamador (grep). A chave do
  cache (`SuggestionCache.kt:18`) não inclui o estado do dicionário pessoal, e a consulta ao cache
  acontece **antes** da checagem de palavra pessoal (`EngineSuggestionProvider.kt:98` vs `:104-105`).
  Uma palavra que o usuário acabou de adicionar ao dicionário pode continuar sendo "corrigida" a
  partir do cache, contra a promessa de `MultiLexicon.suggest`
  (`core/lang/DictionaryLexicon.kt:167-171`) de nunca corrigir palavra do usuário.
* **M2. `voiceImeId()` faz uma consulta de binder a cada aparição do teclado.**
  `applyAppearance` (`ime/TecladoExpansor.kt:325-330`) chama `voiceImeId()` (`:782-792`), que faz
  `InputMethodManager.enabledInputMethodList` — consulta ao `InputMethodManagerService` — na main
  thread, em `onStartInputView` (`:199`) e em toda emissão de settings (`:136-140`). Deveria ser
  memoizado/assíncrono.
* **M3. `emojiEnabled` não é respeitado no teclado.** A chave só é lida na tela de Configurações
  (`ui/screens/SettingsScreen.kt:299-304`); `toggleEmojiPanel` (`ime/TecladoExpansor.kt:693-696`) e a
  tecla `SpecialKey.EMOJI` (`ime/keyboard/LayoutsDoTeclado.kt:126`) não consultam
  `settings.emojiEnabled`. Desligar emojis não desliga nada.
* **M4. `docs/PRIVACY.md` §3 lista um arquivo que não existe.** A tabela cita
  `files/emoji_recents.json` ("até 40 emojis"); não há nenhuma escrita desse arquivo (grep:
  `emoji_recents` só aparece como *chave de preferência* em `RepositorioDeConfiguracoes.kt:190`). Os
  recentes são só de memória (`core/emoji/EmojiRepository.kt:226-241`, `recentList`). O documento
  também está inconsistente com a §1 sobre a área de transferência (ver H1).
* **M5. Versão de arquivo não é validada no armazenamento.** `ArquivoDeComandos.CURRENT_VERSION` existe
  (`core/model/Comando.kt:38-40`), mas `RepositorioDeComandos.load` (`:125-135`) nunca lê `version` e
  `persist` sempre grava `CURRENT_VERSION`. Um downgrade (ou um `commands.json` de outra build)
  decodifica com `ignoreUnknownKeys` — descartando campos desconhecidos — e a próxima gravação
  apaga esses campos de forma definitiva. Tolerância de versão só existe no backup
  (`core/backup/BackupCodec.kt:155-167`), não no estado primário.
* **M6. Comando `confirmBeforeExpand` é ignorado pelo caminho automático.**
  `onSpace` expande comandos quando `commandActivation == AUTOMATIC`
  (`core/typing/MotorDeDigitacao.kt:173-186`) sem consultar `command.confirmBeforeExpand`
  (`core/model/Comando.kt:24-25`), que existe justamente para pedir confirmação. Expansão
  irreversível (o token já foi apagado em `expandCommand`, `:464-472`) sem confirmação.
* **M7. `expansionsAllowed` libera expansão em campo de e-mail.** `PerfilDoCampo.kt:31` exclui
  `secure/numeric/uri` mas não `email`, enquanto `suggestionsAllowed` (`:34`) exclui. Não há
  justificativa no documento; um corpo de comando (que pode conter dado pessoal) é inserido em
  campo de e-mail sem confirmação.
* **M8. `AtomicFiles` deixa `.tmp` órfão sem recuperação.** Ver B1: após um crash entre `delete` e
  `rename`, o arquivo novo está em `*.tmp` e `readText` (`AtomicFiles.kt:16-20`) nunca o considera.
  Não há caminho de recuperação documentado nem implementado.

---

## 4. LOW

* **L1. Código morto sem guarda de campo.** `MotorDeDigitacao.commandSuggestionsForCurrentToken`
  (`core/typing/MotorDeDigitacao.kt:428-431`) é o único ponto de comando que **não** checa
  `editor.expansionsAllowed`. Hoje não tem chamador, mas é uma mina armada para a próxima
  integração. `expandCommandById` (`:480-481`) e `keepTypedWord` (`:565-568`) também estão mortos.
* **L2. `android:lint { abortOnError = false; checkReleaseBuilds = false }`**
  (`app/build.gradle.kts:109-112`): nenhuma checagem de segurança de manifesto (componente
  exportado, permissão) bloqueia um release. Para um teclado isso é caro.
* **L3. `AtividadePrincipal` exportada aceita navegação por extra de qualquer app**
  (`AndroidManifest.xml:32-43`, `ui/AtividadePrincipal.kt:55-79,95-104`). Valores desconhecidos caem em
  `Screen.Home`, então não há escrita nem leitura induzida — mas qualquer app pode abrir a UI de
  configurações sobre si mesmo. Aceitável; apenas registrar.
* **L4. Backup exportado é JSON legível** (`core/backup/BackupCodec.kt:109-126`), por decisão
  documentada (`PRIVACY.md` §8). O arquivo contém todos os corpos de comando; não há aviso na tela
  de exportação sobre o que ele contém.
* **L5. `LEARNING` sem `noSuggestions`.** `PerfilDoCampo.learningAllowed` (`PerfilDoCampo.kt:37-38`)
  não exclui `noSuggestions`. Na prática é inalcançável, porque o aprendizado só dispara a partir
  de um chip da faixa (`MotorDeDigitacao.kt:503-516`) e a faixa está vazia nesses campos — mas a
  condição está escrita de forma incompleta.
* **L6. Duas IPC por tecla, não uma.** `typeCharacter` faz `setComposingText` + `refreshContext`
  (`getTextBeforeCursor`), e `syncCursor` ainda chama `refreshSelection` (no-op em
  `SessaoDeEntradaAndroid.kt:44-46`). O KDoc de `MotorDeDigitacao.kt:33-35` fala em "um round trip".
* **L7. Cache de sugestão é documentado como single-thread** (`SuggestionCache.kt:14`) e é
  alimentado apenas da main — correto hoje; se algum dia o motor de sugestão for chamado de
  `Dispatchers.Default`, corrompe silenciosamente (o `LinkedHashMap` em modo access-order não é
  thread-safe).

---

## 5. Matriz promessa × código

| Promessa | Situação no código | Veredito |
|---|---|---|
| Sem `INTERNET`, sem backend, sem analytics | `AndroidManifest.xml:11` só `VIBRATE`; nenhuma dependência de rede em `build.gradle.kts:115-136`; grep por `http/socket/okhttp/firebase/analytics/WebView` em `src/main` = zero ocorrências de código | **Confirmado** |
| Sem histórico de digitação | nada grava texto digitado; só dicionário pessoal por toque explícito (`TecladoExpansor.kt:544-546`) e recents de emoji em RAM (`EmojiRepository.kt:102`) | **Confirmado** |
| Nada de campo de senha sai do campo | nenhum caminho encontrado do conteúdo do campo para léxico, dicionário pessoal, corretor do sistema ou disco: `suggestionsAllowed`/`learningAllowed`/`expansionsAllowed` cobrem `secure` em `MotorDeDigitacao.kt:394,450,485,507,591` e `TecladoExpansor.kt:503` | **Confirmado** (com as ressalvas de UI em H2/H3) |
| Tudo desligado em campo seguro | escrita sim; **interface não** (chips de comando, painel de comandos, painel de transferência), e o corretor do sistema fica habilitado sob `NO_PERSONALIZED_LEARNING` | **Não confirmado** (H2, H4) |
| `IME_FLAG_NO_PERSONALIZED_LEARNING` respeitado | `learningAllowed` respeita (`PerfilDoCampo.kt:38`); sugestão local continua ativa; corretor externo continua ativo | **Parcial** (H4) |
| Escrita atômica | `delete` antes do `rename`, sem `fsync` de diretório, temporário de nome fixo, gravação concorrente fora de lock, resultado descartado | **Não confirmado** (B1) |
| Sem log de conteúdo do usuário | zero `Log.*`/`println`/`printStackTrace` em `src/main`; todos os `catch` descartam a exceção (`catch (_: Throwable)`) | **Confirmado** |
| Área de transferência só no painel | leitura automática em `onStartInputView` | **Não confirmado** (H1) |
| `allowBackup=false` + regras | `AndroidManifest.xml:16-18` e `res/xml/data_extraction_rules.xml:3-16` excluem todos os domínios | **Confirmado** |
| Componentes exportados mínimos | só `AtividadePrincipal` (launcher) e o IME com `BIND_INPUT_METHOD` (`AndroidManifest.xml:33,46-48`); sem provider/receiver/WebView | **Confirmado** |
| Arquivos legíveis só pelo app | `filesDir` nos dois repositórios (`RepositorioDeComandos.kt:29`, `RepositorioDeDicionarioPessoal.kt:27`); nada em armazenamento externo | **Confirmado** |

---

## 6. O que dá para afirmar só pelo código, e o que exige aparelho

**Verificável por leitura (não precisa de aparelho):**

1. Ausência de `INTERNET` e de qualquer API de rede — o manifesto e o grafo de dependências bastam.
2. Ausência de log de conteúdo e de histórico de digitação.
3. Cobertura de `secure` no motor (matriz da §5), com as duas exceções de UI (H2) e a guarda de
   palavra em vez de campo (H3).
4. As três leituras bloqueantes de disco na main (B2) e a serialização JSON na thread chamadora
   (H8, M1).
5. A não atomicidade e a corrida de gravação (B1): é lógica, não timing.
6. O recálculo de sugestão por tecla e o render triplo (H5, H6), e que `collect` roda mesmo com
   palavra conhecida (H5) — dá para provar por instrumentação de teste unitário, sem emulador.
7. A ordem de grandeza de alocação por tecla (`WordTrie.search`: `FloatArray` de
   `(depthLimit+2) × (n+1)` por chamada) é aritmética, não medição.
8. Prefixo de comando congelado (H7) e `emojiEnabled` inerte (M3) são bugs de ligação.

**Exige medição em aparelho (não afirmar sem número):**

1. Latência toque → caractere e jank do primeiro frame do teclado. `docs/PERFORMANCE.md` §6 já
   admite que não foi medido; a §3 mede **só** `Lexico.suggest` em JVM de desktop (87,6 µs médio),
   o que **não** cobre o caminho completo de uma tecla (IPC + `refresh` + três renders + trie).
   A frase de `PERFORMANCE.md:60-61` sobre "sem alocação relevante" não é sustentada por nenhuma
   medição e é contrariada pelo código.
2. Tempo de carga do léxico em ARM (469 ms é medição de desktop) e o efeito no primeiro frame.
3. PSS real e comportamento sob pressão de memória com pt+en carregados (~6,7 MiB só de léxico).
4. Se o render triplo da faixa derruba frames num aparelho modesto — a única forma honesta de
   decidir se H6 é cosmético ou visível.
5. Se `runBlocking` de B2 chega a ANR: precisa de `dumpsys`/StrictMode em release e de um processo
   de teclado frio.

Recomendação de verificação antes de qualquer release: ligar `StrictMode` com
`detectDiskReads`/`detectDiskWrites` + `penaltyLog` em build interno por uma sessão de uso normal.
Isso teria pego B2, H1 e H8 sozinho.
