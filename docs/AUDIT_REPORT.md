# Auditoria técnica independente — Expansor IME

## Cabeçalho

**Escopo.** Todo o código de produção em `app/src/main/java/com/expansor/keyboard/`
(`ime/**`, `core/typing`, `core/suggest`, `core/expansion`, `core/store`, `core/text`,
`core/input`, `core/clipboard`, `core/emoji`, `core/lang`, `ui/**`), `AndroidManifest.xml`,
`app/build.gradle.kts`, `build.gradle.kts`, `res/xml/method.xml`, os assets de `app/src/main/assets`,
os 15 arquivos de teste de JVM e os 2 de instrumentação, e a documentação de `docs/**` + `README.md`,
incluindo os quatro relatórios de `docs/review/`.

**Método.** Auditoria **estática de leitura**: abri e li os arquivos; não executei nada. Nenhum
comando `adb`, emulador, Gradle, build ou teste foi rodado — o aparelho e o build pertencem a outro
processo, conforme a regra do dono do projeto. Nada foi instalado, nada fora da pasta do projeto foi
tocado, nenhum arquivo além deste foi criado ou modificado, nada foi commitado.

**Estado auditado.** Árvore de trabalho em `C:\Users\Micro\Desktop\playground\text-copy`, em
**19/12/2026, ~21:40 (horário local)**. **Não existe repositório git** nesta pasta (`git rev-parse`
→ *not a git repository*), portanto não há commit identificável: o que foi auditado é o estado dos
arquivos no disco.

> **Ressalva de método importante:** a árvore foi **modificada durante esta auditoria**. Enquanto eu
> lia, `ExpansorIme.kt` foi regravado às 21:32 e a documentação entre 21:32 e 21:34 (o arquivo de
> `ExpansorIme.kt` que li na primeira passagem tinha 991 linhas; o estado final tem 997 e conteúdo
> diferente na tecla `SpecialKey.COMMANDS`). **Todas as referências `arquivo:linha` deste relatório
> foram reconferidas contra o estado de 21:32–21:34.** Se a árvore mudar de novo, os números de
> linha podem deslocar; o achado continua válido pelo trecho de código citado.

**O que NÃO foi verificado (e não pode ser, por leitura):**

* Comportamento no aparelho do dono (Moto G47): latência toque→caractere, jank do primeiro frame,
  PSS real, se o teclado aparece/seleciona, se a linha de baixo fica sob o gesto de voltar.
* TalkBack real: a árvore de nós eu confirmo no código; a *experiência* com leitor de tela (foco por
  gesto, anúncio, ordem de foco) não.
* Apps hospedeiros reais (WebView, Compose, Gmail, WhatsApp): toda afirmação sobre
  `deleteSurroundingText` dentro de composição, `KEYCODE_DPAD_*`, `performEditorAction` ou
  redação de clipboard depende do host e está marcada como tal.
* Os números de `PERFORMANCE.md` e `TEST_REPORT.md` (execuções anteriores, em emulador/JVM). Eu
  **verifiquei a coerência interna** deles com o código e com a contagem real de testes; não os
  reproduzi.
* O APK assinado: o `merged_manifest` em `app/build/` foi usado apenas como evidência secundária do
  manifesto mesclado.

---

## 1. Veredito

**APROVADO COM RESTRIÇÕES.**

| Severidade | Abertos |
|---|---|
| BLOCKER | **0** |
| HIGH | **4** |
| MEDIUM | **7** |
| LOW | **6** |

Os dois defeitos que a rodada anterior classificou como bloqueadores e que eu considerei os mais
graves — a busca dos painéis impossível de usar e o espaço automático entrando no meio de
e-mail/URL/decimal — **estão genuinamente corrigidos no código**, com teste de regressão de JVM
apontando para cada um. A escrita em disco também é atômica de verdade agora. O núcleo de digitação
(composição, commit, autocorreção, desfazer, tokens de comando) está em bom estado e é a parte mais
bem testada do projeto.

**Frase que resume o risco residual:** o que sobrou não é o teclado errando a palavra — é o
*produto* errando a política em três pontos onde a correção foi aplicada no lugar errado (a tecla de
comando foi bloqueada em campo de senha, mas o botão da barra de ferramentas que faz a mesma coisa
não; o `typedTrigger` foi ensinado ao motor, mas os dois chamadores que importam não o passam; o
`email` foi excluído da pontuação inteligente, mas não da autocorreção), mais uma consequência
geométrica nova do painel de busca: **a janela do IME passa a pedir 556 dp de altura, o que não cabe
em paisagem** (`ExpansorIme.kt:803` + `:988`; `PERFORMANCE.md:114` mede 336 dp sem painel).

Nada aqui impede o uso diário em retrato, no campo de texto comum, com as configurações padrão.

---

## 2. Defeitos abertos, por severidade

### HIGH

#### H-1. Comando digitado em caixa mista nunca expande — nem pelo chip, nem no modo automático

* **Onde:** `app/src/main/java/com/expansor/keyboard/ime/ExpansorIme.kt:663`
  (`engine.expandCommand(command)`, sem `typedTrigger`);
  `app/src/main/java/com/expansor/keyboard/core/typing/TypingEngine.kt:216`
  (`return expandCommand(command)` dentro de `autoExpandCommand`, também sem `typedTrigger`);
  validação que falha em `TypingEngine.kt:474`
  (`if (!withSpace && !before.endsWith(tokenText)) return false`, com `tokenText` montado a partir de
  `command.trigger`, sempre minúsculo — `CommandMatcher.kt:109-110` casa sem diferenciar caixa).
* **Sintoma:** o chip "Expandir /bomdia" aparece (o detector casa sem caixa,
  `CommandMatcher.kt:109`), o usuário toca nele e **nada acontece**; com ativação `AUTOMATIC`, o
  espaço depois do gatilho não expande nada.
* **Cenário concreto:** ativar caps lock (dois toques em ⇧), digitar `/BomDia`, tocar no chip →
  `expandCommand` compara o texto à esquerda do cursor com `/bomdia`, não casa, devolve `false`;
  `ExpansorIme.kt:664` não limpa `pendingCommand`, o chip fica na faixa e o campo continua com
  `/BomDia`. Com `CommandActivation.AUTOMATIC` e o mesmo `/BomDia`, `onSpace` chama
  `autoExpandCommand()` → `false` → o campo recebe `/BomDia ` e o token deixa de ser detectável (o
  detector exige o token colado ao cursor): a expansão fica **impossível** até o usuário apagar e
  digitar de novo.
* **Por que passou:** o parâmetro `typedTrigger` foi criado (`TypingEngine.kt:459`), a detecção sem
  caixa também (`CommandMatcher.kt:77-82`), e **o único chamador que o usa é o chip de sugestão**
  (`TypingEngine.kt:559`). Os dois caminhos reais — chip de confirmação e expansão automática — não
  passam nada. Os testes de regressão usam gatilho minúsculo
  (`TypingEngineTest.kt:444-456`, `:459-466`), então não pegam.
* **Correção sugerida:** em `autoExpandCommand` e em `ExpansorIme.onCommandChipClicked`, passar
  `typedTrigger = CommandTokenDetector.detect(contextBefore, prefix)?.trigger ?: command.trigger`
  (é exatamente o valor que `onCommandChipChanged` já recebe e descarta, `ExpansorIme.kt:562-565`).

#### H-2. Campo de e-mail continua com sugestões **e autocorreção** — e o endereço digitado é alterado

* **Onde:** `app/src/main/java/com/expansor/keyboard/core/input/FieldProfile.kt:31`
  (`expansionsAllowed = !secure && !numeric && !uri`) e `:34`
  (`suggestionsAllowed = !secure && !noSuggestions && !numeric && !uri`) — **`email` não aparece em
  nenhuma das duas**, embora exista `FieldProfile.email` e ele seja usado para o layout
  (`ExpansorIme.kt:195`) e para a pontuação inteligente (`TypingEngine.kt:254`).
* **Sintoma:** num campo `TYPE_TEXT_VARIATION_EMAIL_ADDRESS` o teclado sugere e autocorrige como num
  campo de texto comum.
* **Cenário concreto:** no campo "Para:" do Gmail (ou no e-mail de login), digitar `joao` `.`
  `silva` `@` `gmail` `.` `com`. No `.` depois de `joao`, `onPunctuation` chama
  `commitComposingWord` (`TypingEngine.kt:257-258`), que consulta o autocorretor
  (`TypingEngine.kt:623-639`); o portão de URL/e-mail do motor
  (`PolicyAutocorrectEngine.kt:80`, `TextRules.insideUrlOrEmail`) **não dispara**, porque ainda não
  há `@` nem domínio no texto; `joao` é palavra desconhecida com irmã acentuada no léxico →
  vira **`joão`**. O campo recebe `joão.silva@gmail.com`: um endereço que não existe, e no campo de
  login o usuário vê "usuário ou senha inválidos".
* Nota: a parte do domínio está protegida (depois do `@`, `insideUrlOrEmail` devolve `true`); só o
  **início do endereço** é vulnerável, que é justamente onde nomes próprios aparecem.
* **Contradiz documentação:** `docs/AUTOCORRECTION.md:163` afirma "Campo de e-mail / URI |
  Sugestões: **não** | Autocorreção: **não** | Aprendizado: **não** | Suplemento: **não**". Só URI é
  verdade.
* **Correção sugerida:** incluir `&& !email` em `suggestionsAllowed` (e decidir explicitamente sobre
  `expansionsAllowed`, hoje também aberto para e-mail — ver M-3 da revisão de privacidade, ainda
  sem resposta no código).

#### H-3. O painel de comandos abre em campo de senha pelo botão da barra de ferramentas — o bloqueio foi posto na tecla que não existe

* **Onde:** o bloqueio novo está em `ExpansorIme.kt:461-466`
  (`SpecialKey.COMMANDS -> if (!currentProfile.expansionsAllowed) toast(...) else togglePanel(...)`);
  o caminho que o usuário realmente usa é `ExpansorIme.kt:934`
  (`override fun onCommands() = togglePanel(commandsPanelInstance())`), **sem guarda nenhuma**, ligado
  ao botão da barra em `ToolbarView.kt:48` e visível em qualquer campo
  (`ExpansorIme.kt:341-346`, `showCommands = s.showCommandButton`, sem consulta ao perfil).
  Conteúdo exposto: `ime/panels/ListPanels.kt:243-244` desenha
  `"$prefix${command.trigger}"` + `"${command.displayName} · ${preview}"` com **70 caracteres do corpo
  de cada comando**.
* **Sintoma:** sobre um campo de senha aparece a lista dos comandos do usuário — com os corpos, que
  neste produto são frequentemente senhas, CPF, endereço.
* **Cenário concreto:** abrir o campo de senha do banco (o teclado entra em modo seguro, sem
  sugestões), tocar no ícone de grade da barra → o painel abre e lista `/cpf`, `/senha`,
  `/cartao` com o texto de cada um.
* **Por que é grave e por que é fácil de não ver:** `SpecialKey.COMMANDS` **não é emitido por tecla
  nenhuma** — não existe chave `COMMANDS` em `KeyboardLayouts.kt`. O único caminho vivo é
  `onCommands()`, que é o não protegido. O bloqueio está em código morto e o relatório anterior foi
  lido como "corrigido".
* **Contradiz documentação:** `docs/PRIVACY.md:62-64` — "o chip nem aparece, `expandCommand()`
  retorna `false` e **o painel de comandos se recusa a abrir**: ele mostraria os seus textos".
* **Correção sugerida:** mover a guarda para `togglePanel`/`onCommands` (um único ponto:
  `togglePanel` recusa painéis que exibem dados do usuário quando `!currentProfile.expansionsAllowed`)
  e deixar a barra de ferramentas esconder o botão nesses campos.
* Observação de escopo: o painel de **clipboard** em campo de senha é decisão documentada
  (`PRIVACY.md:68-70`) e eu **não** contesto; o de comandos não é.

#### H-4. Com o painel de busca aberto a janela do IME pede 556 dp — não cabe em paisagem, e a última fileira de teclas sai da tela

* **Onde:** `ExpansorIme.kt:800-803`
  (`val panelHeight = if (typingPanel) dp(PANEL_TYPING_HEIGHT_DP) else keysHeight` e
  `frame.layoutParams … height = keysHeight + panelHeight`), `ExpansorIme.kt:988`
  (`PANEL_TYPING_HEIGHT_DP = 220`), `ExpansorIme.kt:370-374` (`keysHeightDp`), `:284` e `:289`
  (faixa 30 dp + barra 34 dp por fora do frame).
* **Sintoma:** a janela do IME cresce 220 dp quando o painel de emoji/comandos abre; em tela baixa a
  altura pedida excede a tela, o `LinearLayout` raiz é medido com o `AT_MOST` da tela e as fileiras
  de baixo ficam **clipadas** — a barra de espaço e o Enter.
* **Cenário concreto (com números do próprio projeto):** `PERFORMANCE.md:114` mede a janela do
  teclado **sem painel** em 336 dp (no emulador 1080×2340 @420 dpi, ou seja 411×891 dp). Com o painel
  de busca aberto: 336 + 220 = **556 dp**. Em paisagem a mesma tela tem **411 dp** de altura. Abrir a
  busca de emoji em paisagem no Moto G47 → a janela quer 556 dp em 411 dp disponíveis; as ~145 dp
  finais (a fileira `?123 , 😊 espaço . enter`) ficam fora da área visível. O usuário não consegue
  confirmar/expandir o resultado da busca e a única saída é o ✕ do painel.
* `docs/ACCESSIBILITY_VALIDATION.md:187-189` já admite o risco ("pode deixar pouco espaço para o
  campo de texto"), mas mediu **só em retrato** e subestima o efeito: em paisagem não é "pouco
  espaço para o app", é **tecla faltando**.
* **Correção sugerida:** dimensionar o painel como
  `min(220 dp, alturaDisponível − alturaMínimaDasTeclas − faixa − barra)` (usando
  `resources.configuration.screenHeightDp`) em vez da constante, e reavaliar em
  `onConfigurationChanged`.
* Depende do host só em parte: o cálculo é determinístico; o que exige aparelho é confirmar se o
  `InputMethodService` clampa ou deixa a view transbordar na rom do Moto.

### MEDIUM

#### M-1. O corretor do sistema morre para sempre no primeiro `onDestroy` do serviço

* **Onde:** `ExpansorIme.kt:151` (`container.spellChecker.close()` em `onDestroy`) +
  `EngineFactories.kt:52-68` (`SpellCheckerHolder` guarda `provider` em `by lazy` e `close()`
  propaga) + `AppContainer.kt:53` (`spellChecker` é `by lazy`, **um por processo**) +
  `SystemSpellCheckerProvider.kt:87` (`if (closed …) deliver(NO_WORDS)`) e `:67` (`isAvailable`
  devolve `false` quando `closed`).
* **Sintoma:** depois da primeira vez que o serviço do teclado é destruído, o suplemento do corretor
  do sistema para de existir até o processo morrer.
* **Cenário concreto:** o usuário troca para outro teclado e volta (o Android desvincula e
  re-vincula o serviço → `onDestroy` → `onCreate` no mesmo processo), ou o sistema descarrega o
  serviço com o app ainda vivo. A partir daí `SystemSpellCheckerProvider.closed == true`
  permanentemente; `maybeEnrichWithSystemSpellChecker` (`ExpansorIme.kt:543`) chama
  `requestSuggestions`, que entrega lista vazia na hora. Nenhum erro, nenhum aviso: a configuração
  "Corretor do sistema" continua marcada como ligada e não faz nada.
* **Correção sugerida:** não fechar o provedor no `onDestroy` (é um objeto de processo, sem sessão
  presa) ou recriá-lo no `onCreate` (um `close()` que permite reabrir).

#### M-2. Com "ponto por espaço duplo" desligado, a segunda barra de espaço é descartada em silêncio

* **Onde:** `TypingEngine.kt:189-200`: a regra do espaço duplo vem antes, e depois dela
  `if (contextBefore.endsWith(" ")) return`.
* **Sintoma:** o usuário não consegue digitar dois espaços seguidos.
* **Cenário concreto:** Configurações → desligar "ponto com espaço duplo" → digitar `oi`, tocar em
  espaço (→ `oi `, correto) e tocar em espaço de novo → `onSpace` não encontra palavra em
  composição, a regra do espaço duplo está desligada, `contextBefore` termina em `" "` → `return`.
  Toques seguintes idem. O campo fica `oi ` para sempre; em texto simples (uma lista, um poema, um
  indent) isso é perda de entrada do usuário.
* Nota: com a regra ligada (padrão) o comportamento é o desejado (`. `); o defeito é só na
  configuração desligada, e o teste de regressão cobre apenas o caso ligado
  (`TypingEngineTest.kt:413-422`).
* **Correção sugerida:** só engolir o espaço quando o espaço anterior tiver sido inserido pela
  própria pontuação inteligente (marcar o último commit), ou testar "o caractere antes do espaço não
  é espaço" em vez de "termina em espaço".

#### M-3. `Command.confirmBeforeExpand` é ignorado na ativação automática

* **Onde:** `core/model/Command.kt:25` (o campo existe), `ui/screens/CommandEditScreen.kt:292`
  (editável), e `TypingEngine.kt:211-217` (`autoExpandCommand` não o consulta);
  `ExpansorIme.kt:663` (o chip de confirmação também não o consulta, mas ali a confirmação é o
  próprio toque).
* **Sintoma:** o usuário marca "confirmar antes de expandir" e o comando é expandido
  irreversivelmente assim que ele digita o espaço.
* **Cenário concreto:** comando `/pix` com corpo longo marcado para confirmar; ativação
  `AUTOMATIC`; digitar `/pix` + espaço no WhatsApp → `expandCommand` **apaga** o token
  (`TypingEngine.kt:483-491`) e insere o texto; não há desfazer para expansão (só para
  autocorreção, `TypingEngine.kt:574`).
* **Correção sugerida:** em `autoExpandCommand`, `if (command.confirmBeforeExpand) return false`
  (cai no caminho do chip, que já existe).

#### M-4. A revisão monotônica das gravações não é atômica em relação à escrita

* **Onde:** `core/store/CommandRepository.kt:132-143` (e o mesmo padrão em
  `PersonalDictionaryRepository.kt:87-97`): `val revision = ++writeRevision` no chamador,
  `scope.launch { if (revision < writeRevision) return@launch; AtomicFiles.writeText(...) }` em
  `Dispatchers.IO` (`AppContainer.kt:29`).
* **Sintoma:** a checagem acontece **antes** de entrar no lock do arquivo
  (`AtomicFiles.kt:37-38`); duas corrotinas podem passar pela checagem e adquirir o lock na ordem
  inversa, deixando no disco o snapshot mais antigo.
* **Cenário concreto:** dois toques rápidos em "favoritar" no app administrativo (`setFavorite` →
  `mutate` → `persist`). Corrotina da revisão 1 passa pela checagem (`writeRevision == 1` naquele
  instante) e é desselecionada antes de pegar o lock; a revisão 2 incrementa, passa e grava; a 1
  acorda, pega o lock depois e grava por cima. O arquivo final descreve o estado anterior ao último
  toque, e a UI (que lê o `StateFlow`) mostra o estado novo — divergência silenciosa até o próximo
  processo.
* A janela é de microssegundos e não é reproduzível sem instrumentação; é um defeito de desenho, não
  uma observação de campo. `docs/PERFORMANCE.md:102-103` afirma "só a revisão mais nova chega ao
  disco, **com um `Mutex` por arquivo**": não há `Mutex` (é `synchronized` sobre um `Any`,
  `CommandRepository.kt:34`) e a garantia não é total.
* **Correção sugerida:** mover o teste de revisão para dentro do `synchronized` de
  `AtomicFiles.writeText` (ou usar `Mutex` + escrita serializada numa única thread).

#### M-5. `Settings.emojiEnabled` continua inerte — desligar "Emojis" não desliga nada

* **Onde:** a chave existe e é editável (`core/model/Settings.kt:106`,
  `ui/screens/SettingsScreen.kt:299-300`), mas **nenhuma linha do IME a lê** (busca por
  `emojiEnabled` em `ime/` → zero): a tecla é colocada sempre (`KeyboardLayouts.kt:126`) e
  `ExpansorIme.toggleEmojiPanel` (`:747-750`) não consulta nada.
* **Cenário concreto:** desligar "Emojis" nas configurações → abrir um campo de texto → a tecla 😊
  está lá e abre o painel normalmente.
* **Correção sugerida:** condicionar `bottomAlphaRow` (que precisaria do `Settings`) e
  `toggleEmojiPanel` a `s.emojiEnabled`, com um fallback `,`/`.` na posição da tecla.

#### M-6. Formulário de variáveis pode ficar aberto sobre um painel, e as teclas vão para a busca do painel

* **Onde:** `ExpansorIme.kt:660-677` (`onCommandChipClicked` mostra o formulário sem fechar o painel)
  e `ExpansorIme.kt:715-719` (`panelTextSink()` devolve **primeiro** `activePanel as? PanelTextSink`
  e só depois `variableForm`).
* **Sintoma:** o usuário vê o formulário de variáveis e digita; os caracteres vão para o campo de
  busca do painel que estava aberto.
* **Cenário concreto:** digitar `/ola` (comando com `{{nome}}`), o chip aparece na faixa, abrir o
  painel de comandos pelo ícone da barra (a faixa continua desenhada por cima, `renderStripNow` não
  conhece o painel) e tocar no chip pendente → `variableForm.show()` com o painel aberto. Tocar em
  `a`,`n`,`a` escreve no campo de busca do painel; o chip de variável continua com o cursor piscando
  e nada é preenchido.
* **Correção sugerida:** `closePanel()` dentro de `onCommandChipClicked` antes de
  `variableForm.show()` (um painel por vez), ou inverter a prioridade de `panelTextSink()`.

#### M-7. Reaplicar aparência reabre o painel aberto: apaga a busca em digitação e relê o clipboard

* **Onde:** `ExpansorIme.kt:355-358`
  (`(activePanel as? SimplePanelView)?.let { it.setColorsProvider { colors }; it.onOpen() }`) dentro
  de `applyAppearance()`, que roda a cada emissão de `container.settings.settings`
  (`ExpansorIme.kt:141-146`). `CommandPanelView.onOpen` (`ListPanels.kt:212-215`) chama
  `activateSearch(false)`, que zera `query` (`ListPanels.kt:199-210`).
* **Cenário concreto:** painel de comandos aberto, modo busca ativo, o usuário digita `bom`; em
  seguida faz toque longo na barra de espaço (gesto que existe com o painel aberto, porque as teclas
  ficam visíveis) → `toggleLanguage` → `container.settings.update` (`ExpansorIme.kt:881-888`) → o
  `StateFlow` emite → `applyAppearance` → `onOpen` → **`query` volta a `""` e o filtro digitado
  desaparece**.
* No painel de clipboard o mesmo caminho re-executa `store.startWatching()` → `captureCurrent()`
  (`ClipboardPanelView.onOpen`, `ListPanels.kt:329-334`; `ClipboardStore.kt:35-42`): lê o clipboard
  de novo. É dentro do painel aberto, então não quebra a promessa, mas é leitura repetida por um
  motivo que não é o usuário.
* **Correção sugerida:** separar `applyColors()` (idempotente) de `onOpen()` (efeito colateral) e
  chamar só o primeiro em `applyAppearance`.

### LOW

#### L-1. A faixa de 30 dp reaparece com comando pendente e a janela cresce, porque o cálculo da altura das teclas não a considera

* `ExpansorIme.kt:621-624` devolve 30 dp de altura à faixa quando há comando pendente ou desfazer,
  mesmo com `showSuggestionStrip = false`; mas `keysHeightDp` (`:370-374`) calculou a área das teclas
  assumindo faixa com altura 0.
* **Cenário:** desligar a faixa de sugestões (Altura = Compacto, 288 dp), digitar um comando → o chip
  aparece → a janela passa de 288 para 318 dp e empurra as teclas 30 dp para baixo da área escolhida
  pelo usuário.
* **Correção:** recalcular `frame`/`keysHeightDp` quando a faixa for forçada a aparecer.

#### L-2. Código morto que ainda parece contrato

`TypingEngine.onDeleteWord` (`:307`) só é chamado por teste (`TypingEngineTest.kt:207`) — o toque
longo em ⌫ repete `onBackspace` (`KeyboardView.kt:457-474`); `TypingEngine.keepTypedWord` (`:598`),
`commandSuggestionsForCurrentToken` (`:440`) e `expandCommandById` (`:499`) não têm chamador de
produção; `TypingEngine.resetShift` (`:344`) também não — e é justamente a peça que falta para o
estado de shift view/engine (L-6). **Correção:** apagar ou ligar.

#### L-3. `Settings.emojiRecentsLimit` inerte

A chave existe (`Settings.kt:107`, `SettingsScreen.kt:303-305`) e `EmojiRepository.recentsLimit`
existe (`EmojiRepository.kt:105`), mas **nada liga os dois**: o repositório fica sempre no padrão 40.
Mudar o limite na tela não muda o número de recentes.

#### L-4. Nenhum anúncio para leitor de tela — a revisão de acessibilidade HIGH-3 continua aberta

Busca por `accessibilityLiveRegion`, `announceForAccessibility`, `stateDescription` e
`TYPE_ANNOUNCEMENT` em `app/src/main` → **zero ocorrências**. Consequências inalteradas: o chip
"Expandir /bomdia" e o chip "Desfazer correção" surgem mudos (`ExpansorIme.kt:625-636`), e o valor
digitado no formulário de variáveis não é falado (`VariableFormView.kt:130-170`). Os chips agora são
`isFocusable = true` (`SuggestionStripView.kt:141`), o que resolve o alcance, não o anúncio.

#### L-5. `isAvailable()` do corretor do sistema é chamado na thread principal a cada palavra desconhecida

`ExpansorIme.kt:543` → `SpellCheckerHolder.requestSuggestions` (`EngineFactories.kt:58`) →
`SystemSpellCheckerProvider.requestSuggestions` (`:87`) → `isAvailable()` (`:66`) →
`AndroidSpellService.isAvailable` (`:250-257`) → `TextServicesManager.isSpellCheckerEnabled`, que é
uma consulta ao serviço do sistema. Ocorre em toda palavra com 4+ letras ausente do léxico local.
Memoizar (uma consulta por sessão de campo) elimina a IPC.

#### L-6. Estado de shift diverge entre view e motor depois de `?123` → `ABC`

`KeyboardView.setMode` limpa `shifted`/`capsLock` ao sair de ALPHA (`KeyboardView.kt:167-175`), mas
o motor não é avisado (`ExpansorIme.kt:449-452` não chama nada do motor) e `TypingEngine.resetShift`
não tem chamador. **Cenário:** caps lock ligado → `?123` → `ABC` → as teclas aparecem minúsculas e o
ícone de ⇧ normal, mas a próxima letra sai MAIÚSCULA (o motor ainda tem `capsLock = true`); o
desenho se corrige na primeira tecla, quando `refresh()` emite o estado. Agravante de acessibilidade:
o nó fala "Maiúsculas" enquanto digita maiúscula.

---

## 3. Correções verificadas da rodada anterior

Legenda: **FIX** = corrigido de fato, **PARCIAL** = corrigido no caminho secundário e aberto no
principal, **ABERTO** = não mudou.

| # | Achado original (revisão) | Estado atual | Evidência |
|---|---|---|---|
| 1 | Busca dos painéis impossível: teclado `GONE` com painel aberto (BLOCKER, a11y B1 / qualidade B-4) | **FIX** | `ExpansorIme.kt:794-834` (`applyPanelLayout`): painel `PanelTextSink` mantém `keyboardView.visibility = VISIBLE` e `interactive = true`, painel acima com 220 dp; `EmojiPanelView.kt:410-429` e `ListPanels.kt:268-281` consomem as teclas; teste `ImeEndToEndTest.kt:217` (`emojiSearchIsTypableAndNeverLeaksIntoTheApp`) |
| 2 | Tecla nunca chega ao app com painel aberto | **FIX** | `ExpansorIme.kt:386-401` (o que o sink recusa é descartado, `if (activePanel != null) return`) e `:419-447` para backspace/enter/space |
| 3 | Espaço empilhado depois de pontuação (BLOCKER, qualidade B-1) | **FIX** | `TypingEngine.kt:198-200`; teste `TypingEngineTest.kt:413-422` |
| 4 | Espaço automático no meio de e-mail/URL/decimal (BLOCKER, qualidade B-2) | **FIX** | `TextRules.kt:65-74` (`punctuationContinuesSyntax`) usado em `TypingEngine.kt:254-256`; testes `:425-431` e `:434-441` |
| 5 | Ativação `AUTOMATIC` nunca expandia (BLOCKER, qualidade B-3) | **FIX para gatilho minúsculo; PARCIAL no geral** | `TypingEngine.kt:211-217` chamado de `:176`, `:228`, `:250`; teste `:444-456`; ver **H-1** (caixa mista) |
| 6 | Shift não redesenhava os rótulos (HIGH, QA 1.1) | **FIX** | `KeyboardView.kt:177-188` (`rebuild()` quando a caixa muda); rótulos vem de `KeyboardLayouts.kt:96-106`; descrição de TalkBack idem via `describeKey` |
| 7 | Shift view/engine divergentes após `?123` (HIGH, QA 1.1, 2ª parte) | **ABERTO** | ver **L-6**; `resetShift` sem chamador (`TypingEngine.kt:344`) |
| 8 | Backspace contínuo apagava um a mais ao soltar (HIGH, qualidade H-3) | **FIX** | `KeyboardView.kt:466-467` (`repeatStarted`, `MAX_REPEATS = 200` em `:949`) e `:583-586` (não recomita no UP) |
| 9 | Repetição podia correr sem fim (BLOCKER, QA 1.2) | **FIX** | `KeyboardView.kt:465-466` (teto de 200 ≈ 11 s) + `clearPresses()` em `interactive = false` (`:87-91`, `:692-704`) |
| 10 | Acentos além do primeiro inalcançáveis por leitor de tela (HIGH, a11y H2) | **FIX** | `KeyboardView.kt:838-849` (`ACTION_LONG_CLICK` → `openPopupForAccessibility`), `:756-762` (só itens do popup são publicados), `:800-818` (um nó por item) |
| 11 | Troca de idioma inalcançável por leitor de tela (HIGH, a11y H1) | **FIX** | `KeyboardView.kt:784-786` (`ACTION_LONG_CLICK` no espaço) e `:850-853` (`SpecialKey.LANGUAGE`) |
| 12 | Escrita não atômica / `delete` antes do rename (BLOCKER, privacidade B1) | **FIX** | `AtomicFiles.kt:34-72`: `createTempFile` único + `Files.move(..., REPLACE_EXISTING, ATOMIC_MOVE)`; alvo nunca é apagado |
| 13 | Gravações concorrentes fora de ordem (privacidade B1) | **QUASE** | revisão monotônica em `CommandRepository.kt:136-142` e `PersonalDictionaryRepository.kt:91-96`; falta atomicidade com a escrita — ver **M-4** |
| 14 | Três leituras de disco na main thread ao iniciar (BLOCKER, privacidade B2) | **FIX** | `SettingsRepository.kt:48-54` (defaults + coletor), `CommandRepository.kt:40-50`, `PersonalDictionaryRepository.kt:37-45`, todos em `appScope` = `Dispatchers.IO` (`AppContainer.kt:29`) |
| 15 | Clipboard lido a cada exibição do teclado (HIGH, privacidade H1) | **FIX** | `ExpansorIme.kt:203-209` (não lê; comentário explícito) e `ListPanels.kt:329-334` (`onOpen` → `startWatching`) e `:336-339` (`onClose` → `stopWatching`) + `ExpansorIme.kt:211-214` |
| 16 | Corretor do sistema consultado com `IME_FLAG_NO_PERSONALIZED_LEARNING` (HIGH, privacidade H4) | **FIX** | `FieldProfile.kt:47-48` (`systemSpellCheckerAllowed = suggestionsAllowed && !noPersonalizedLearning`) checado em `ExpansorIme.kt:535` |
| 17 | Resposta atrasada pintava sugestão em campo de senha (HIGH, privacidade H3) | **FIX** | `fieldSessionId` (`ExpansorIme.kt:101`, `:176`, `:542`, `:553`) + recheque de `systemSpellCheckerAllowed` no callback (`:554`) |
| 18 | Chips de comando favorito em campo de senha (MEDIUM, qualidade M-8 / privacidade H2) | **PARCIAL** | faixa protegida em `ExpansorIme.kt:639-644`; **painel** ainda não — ver **H-3** |
| 19 | Painel de comandos em campo sensível fecha sem avisar (HIGH, qualidade H-5) | **FIX** | `ExpansorIme.kt:844-860`: recusa antes de fechar o painel e mostra `toast_expansion_blocked` |
| 20 | Chip de favorito concatenava lixo durante um token (HIGH, qualidade H-4) | **FIX** | `TypingEngine.kt:552-563` (substitui o token quando há token no cursor); teste `:459-466` |
| 21 | Desfazer não funcionava quando a correção veio na pontuação (MEDIUM, qualidade M-2) | **FIX** | `TypingEngine.kt:574-592` aceita separadores (`UNDO_TRAILING_CHARS`, `:706`); `onPunctuation` não zera mais `lastCorrection`; teste `:469-476` |
| 22 | `expandCommand` apagava com composição ativa (MEDIUM, qualidade M-3) | **FIX** | `TypingEngine.kt:466-469` (`finishComposingText` antes de editar) |
| 23 | Mover o cursor descartava a composição (HIGH, qualidade H-2) | **FIX** | `TypingEngine.kt:375` (`finishComposingText`); teste `:479-484` |
| 24 | Shift não limpo por símbolo (MEDIUM, qualidade M-1) | **FIX** | `TypingEngine.kt:157` (`typeSymbol`) e `:270` (`onPunctuation`) |
| 25 | Toque longo em acento escolhia por tremor (LOW, qualidade L-1) | **FIX** | `KeyboardView.kt:498-503` (limiar `POPUP_DRIFT_DP = 6`) |
| 26 | Segundo dedo acertava a tecla sob o popup (LOW, qualidade L-2) | **FIX** | `KeyboardView.kt:438` (toque dentro do popup é consumido) e `:748` (hit-test do popup primeiro) |
| 27 | Tools panel inalcançável e com duas linhas inócuas (HIGH, QA 1.7) | **PARCIAL** | as linhas agora abrem emoji/clipboard (`ListPanels.kt:377-385`), mas **nada abre o painel de Ferramentas**: não há tecla `TOOLS` em `KeyboardLayouts.kt` nem botão em `ToolbarView.kt` — `ExpansorIme.kt:468` e `:736-743` continuam mortos |
| 28 | Gatilho com acento tratado como comando (LOW, qualidade L-3) | **FIX** | `CommandMatcher.kt:63-68` (`isTriggerChar` restrito a `a-zA-Z0-9_-`); teste `TypingEngineTest.kt:487-492` |
| 29 | Faixa redesenhada três vezes por tecla (HIGH, privacidade H6) | **FIX** | `ExpansorIme.kt:595-602` (`stripRenderPosted` → um render por frame) |
| 30 | Motor de sugestão pagava a busca no trie para palavra conhecida (privacidade H5) | **FIX** | `EngineSuggestionProvider.kt:110-115` (`if (known) emptyList()`), documentado em `PERFORMANCE.md:65-69` |
| 31 | Prefixo de comando congelado no autocorretor (privacidade H7) | **FIX** | `PolicyAutocorrectEngine.kt:35` (provider) + `AppContainer.kt:48-50` |
| 32 | `onGetSuggestions`/`getSentenceSuggestions` sem `version` no armazenamento (privacidade M5) | **ABERTO** | `CommandRepository.load` (`:145-155`) ignora `CommandFile.CURRENT_VERSION` (`Command.kt:39`) e regrava sempre a versão atual |
| 33 | `confirmBeforeExpand` ignorado (privacidade M6) | **ABERTO** | ver **M-3** |
| 34 | `expansionsAllowed` libera e-mail (privacidade M7) | **ABERTO** | `FieldProfile.kt:31` |
| 35 | `emojiEnabled` inerte (privacidade M3 / QA 1.11) | **ABERTO** | ver **M-5** |
| 36 | Anúncio para leitor de tela (HIGH, a11y H3) | **ABERTO** | ver **L-4** |
| 37 | Painel de Ferramentas citado como acessível (a11y item 20) | **ABERTO** | ver #27 |

**Resumo da tabela:** 26 achados **FIX**, 3 **PARCIAL**, 5 **ABERTO** entre os 37 conferidos.

---

## 4. Promessas × código

| Promessa | Veredito | Evidência |
|---|---|---|
| **Totalmente offline** | **CONFIRMADO** | `AndroidManifest.xml:11` declara só `VIBRATE`; nenhuma dependência de rede em `app/build.gradle.kts:115-146`; `grep` por `http://`, `okhttp`, `firebase`, `analytics`, `WebView` em `src/main/java` → zero ocorrências de código (só comentários em `CommandMatcher.kt:12` e `TextRules.kt:61`) |
| **Sem dependência de serviço de acessibilidade** | **CONFIRMADO** | nenhum `AccessibilityService`, `BIND_ACCESSIBILITY_SERVICE`, `AccessibilityManager` ou `isTouchExplorationEnabled` em `app/src`; o único `<service>` é o IME com `BIND_INPUT_METHOD` (`AndroidManifest.xml:44-55`); a acessibilidade é um `AccessibilityDelegateCompat` de `View` (`KeyboardView.kt:744`, `:879`) — funciona com zero serviços ligados e não há ramo condicional |
| **Nada digitado é registrado/persistido** | **CONFIRMADO na escrita** (ver ressalva) | zero `Log.*`/`println` em `src/main`; nenhum arquivo recebe texto de campo; o que sobrevive é `commands.json`, `personal_dictionary.json`, DataStore e o backup (`core/store/**`, `core/backup/**`). **Ressalva:** o texto digitado **sai do app** para o corretor do sistema quando ele está ligado — é um app de terceiros, e isso está honestamente documentado em `PRIVACY.md:107-117`; não é telemetria do produto |
| **Campos sensíveis desligados** | **PARCIAL** | motor sim: `secure` cobre `suggestionsAllowed`/`learningAllowed`/`expansionsAllowed` (`FieldProfile.kt:31-38`) e é respeitado em `TypingEngine.kt:406, 624`, `ExpansorIme.kt:535, 644, 848`; teste `TypingEngineTest.kt:253`. **Interface não:** o painel de comandos abre pelo botão da barra (**H-3**). O clipboard em campo de senha é decisão documentada (`PRIVACY.md:68-70`) e está implementada como documentado |
| **`IME_FLAG_NO_PERSONALIZED_LEARNING` respeitado** | **CONFIRMADO** | `EditorProfile.kt:60` lê o flag para `noPersonalizedLearning`; `FieldProfile.kt:38` bloqueia aprendizado e `:48` bloqueia o corretor do sistema; `ExpansorIme.kt:535` aplica antes do pedido e `:554` recheca na resposta |
| **Sem telemetria** | **CONFIRMADO** | nenhuma dependência de analytics/crash-reporting; nenhum `ContentProvider`/`BroadcastReceiver`; `dependenciesInfo { includeInApk = false }` (`app/build.gradle.kts:104-107`) |
| **Sem serviços pagos / chaves de API** | **CONFIRMADO** | nenhuma `BuildConfig` de chave, nenhum SDK; o corretor do sistema é API pública do Android, opcional e desligável (`Settings.systemSpellChecker`) |
| **Sem fontes, APKs ou assets de terceiros embarcados** | **CONFIRMADO** | `find app/src` por `.ttf/.otf/.apk/.so/.png/.webp` → **nada**; as fontes são do sistema (`Typeface.create("sans-serif")`, `KeyboardView.kt:112`); `assets/` contém só 4 `.txt` de léxico e `emojis.json`, gerados por `tools/*.ps1` a partir de dados licenciados (`docs/THIRD_PARTY_LICENSES.md`) |
| **Permissões mínimas** | **CONFIRMADO com nuance** | manifesto próprio: só `VIBRATE`; o **manifesto mesclado do release** tem duas (`app/build/intermediates/merged_manifest/release/.../AndroidManifest.xml:18` `VIBRATE` e `:24` `com.expansor.keyboard.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION`, gerada pelo `androidx.core`, de assinatura própria, sem acesso a nada) |
| **Componentes exportados mínimos** | **CONFIRMADO** | `MainActivity` (launcher, `exported="true"`, `AndroidManifest.xml:31-42`) e o IME (`:44-55`, protegido por `BIND_INPUT_METHOD`); sem provider/receiver/WebView |
| **Backup fora da nuvem** | **CONFIRMADO** | `android:allowBackup="false"` + `dataExtractionRules` + `fullBackupContent=false` (`AndroidManifest.xml:15-17`) |
| **`minSdk 26`, `compileSdk 35`, Kotlin 2.0.21, AGP 8.7.3** | **CONFIRMADO** | `app/build.gradle.kts:27,31-32`; `build.gradle.kts:2-5`; Compose BOM `2024.12.01` (`app/build.gradle.kts:126`), DataStore `1.1.1` (`:124`), kotlinx-serialization `1.7.3` (`:135`) |

---

## 5. Documentação que contradiz o código

1. **`docs/PRIVACY.md:62-64`** — "o chip nem aparece, `expandCommand()` retorna `false` e **o painel
   de comandos se recusa a abrir**: ele mostraria os seus textos, muitos deles senhas ou dados
   pessoais". **Contradito:** `ExpansorIme.kt:934` (`onCommands()`) abre o painel sem nenhuma
   consulta ao perfil; é o caminho do botão da barra, o único alcançável. Ver **H-3**.

2. **`docs/PRIVACY.md:41`** — "| Emojis recentes | `files/emoji_recents.json` (opcional, só glifos) |
   até 40 emojis |". **Contradito:** esse arquivo não existe e nunca é escrito; a busca por
   `emoji_recents` acha apenas a *chave de preferência* (`SettingsRepository.kt:184`). Os recentes
   são só de memória (`EmojiRepository.kt:225-241`, "In memory only — never persisted"). A tabela da
   §3 promete um arquivo a mais do que o código grava (e a §1, logo acima, promete "nada em disco").

3. **`docs/AUTOCORRECTION.md:163`** — "| Campo de e-mail / URI | Sugestões: **não** | Autocorreção:
   **não** | Aprendizado: **não** | Suplemento: **não** |". **Contradito para e-mail:**
   `FieldProfile.kt:31` e `:34` excluem `uri` e **não** excluem `email`; logo, em campo de e-mail há
   sugestões, autocorreção, aprendizado e corretor do sistema. Ver **H-2**.

4. **`docs/PERFORMANCE.md:102-103`** — "a gravação é atômica (`AtomicFiles`: arquivo temporário único
   + `ATOMIC_MOVE`) e **só a revisão mais nova chega ao disco, com um `Mutex` por arquivo**".
   **Parcialmente contradito:** não há `Mutex` nenhum (`CommandRepository.kt:34` é
   `private val writeLock = Any()` com `synchronized`), e a garantia "só a revisão mais nova chega ao
   disco" não é atômica em relação à escrita. Ver **M-4**.

5. **`docs/ACCESSIBILITY_VALIDATION.md:23`** e **`docs/PRIVACY.md:22-25`** — "**Uma única
   permissão**: `VIBRATE`". **Impreciso:** o manifesto mesclado do release tem duas
   (`merged_manifest/release/.../AndroidManifest.xml:18` e `:24`). A segunda é gerada pelo AndroidX,
   não é de acessibilidade e não dá acesso a nada — mas a frase, como está escrita, é falsa para o
   APK final. (`PRIVACY.md:24` já suaviza com "permissão de runtime normal"; a de
   `ACCESSIBILITY_VALIDATION.md` não.)

6. **`docs/ACCESSIBILITY_VALIDATION.md:133`** — lista "**Painéis** (comandos, área de transferência,
   **ferramentas**, variáveis): são views normais, portanto expostas pelo framework". **Contradito
   quanto a ferramentas:** o painel de Ferramentas não é alcançável por caminho nenhum — nenhuma
   tecla emite `SpecialKey.TOOLS` (`KeyboardLayouts.kt` inteiro) e a barra de ferramentas não tem
   botão para ele (`ToolbarView.kt:41-52`, cinco botões: comandos, app, ajustes, clipboard, voz).
   `ExpansorIme.kt:468` e `:736-743` são código morto.

7. **`docs/ACCESSIBILITY_VALIDATION.md:43-44`** — "no Moto G47 … o Expansor funciona exatamente
   igual" e **`:117`** "passa em dispositivo real". **Contradito por `docs/TEST_REPORT.md:15`**
   ("Validação em aparelho físico (Moto G47) … **não executada** (sem acesso ao aparelho)") e
   `:117` ("Nada foi validado em aparelho Motorola"). Os dois documentos não podem estar certos; o
   relatório de testes é o que corresponde ao que foi feito.

8. **`docs/ACCESSIBILITY_VALIDATION.md:52`** — "publica um nó virtual por tecla, com descrição,
   limites, **estado** e ações". **Parcialmente contradito:** descrição, limites e ações existem
   (`KeyboardView.kt:776-794`); "estado" existe **só** para o shift (`isCheckable`/`isChecked`/
   `isSelected`, `:787-791`). Nenhuma outra tecla publica estado, e não há `stateDescription` em
   lugar nenhum do app.

9. **`docs/TEST_REPORT.md:13`** — "**14 testes**" de ponta a ponta; a tabela da §3 lista **13**
   linhas (falta `emojiSearchIsTypableAndNeverLeaksIntoTheApp`, que existe em
   `ImeEndToEndTest.kt:217`). O número 14 está certo (contei 14 `@Test` no arquivo); a tabela é que
   está desatualizada.

10. **`docs/USER_GUIDE.md:153`** — "| Emojis e clipboard | ligar/desligar, **limite de recentes** |".
    **Contradito:** o limite de recentes é inerte (**L-3**) e o liga/desliga de emojis também
    (**M-5**). O manual descreve dois controles que não mudam nada.

11. **`docs/ARCHITECTURE.md:178`** — descreve a validação da expansão como "1. o texto…; 2. o campo
    não é senha/numérico/URI?". Está **correto** para o que verifica, mas omite o passo que decide o
    resultado na prática (comparar o token exato, sensível a caixa) — ver **H-1**. Registro aqui
    porque um leitor da arquitetura conclui que a expansão "só falha se o campo for sensível".

12. **`docs/AUTOCORRECTION.md:95`** e **`docs/TEST_REPORT.md:148`** citam `docs/AUDIT_REPORT.md`
    como fonte existente. Este arquivo passa a existir com esta auditoria; a citação estava
    apontando para um arquivo ausente até agora.

O que **não** encontrei: nenhuma contradição em `docs/KEYBOARD_DESIGN.md` (métricas da grade
conferem com `KeyboardTheme.kt`), `docs/INSTALLATION.md`, `docs/RESEARCH.md`,
`docs/THIRD_PARTY_LICENSES.md` (as licenças citadas correspondem aos geradores em `tools/`).

---

## 6. Riscos que só o aparelho do usuário pode confirmar

1. **Altura da janela com painel de busca em paisagem** (**H-4**). Precisa de um giro de tela real:
   o `InputMethodService` clampa a janela ou deixa a view transbordar? A barra de espaço fica
   alcançável com a busca de emoji aberta? Medir com o layout inspector do Studio ou
   `dumpsys window` em paisagem.
2. **Gesto de voltar sobre a fileira de baixo.** O `paddingBottom` por inset
   (`ExpansorIme.kt:273-281`) foi a correção do defeito #4 de `TEST_REPORT.md`; depende de a ROM da
   Motorola reportar `mandatorySystemGestures` corretamente.
3. **TalkBack real.** Os nós existem (confirmado no código), mas foco por gesto, ordem de foco entre
   teclas e o popup de acentos com leitor de tela ligado nunca foram exercitados
   (`ACCESSIBILITY_VALIDATION.md:174-186` admite). Em especial: o popup aberto por
   `ACTION_LONG_CLICK` publica **só** os itens (`KeyboardView.kt:756-762`) — confirmar que o
   TalkBack consegue sair dele.
4. **Apps hospedeiros e a composição.** `finishComposingText` antes de `deleteSurroundingText`
   (`TypingEngine.kt:466-469`) é a defesa contra WebView; confirmar em Chrome, no Gmail e num campo
   Compose que `/bomdia` + chip não duplica nem perde texto.
5. **Corretor do sistema na ROM da Motorola.** Se existe, se responde dentro de 250 ms e se o texto
   da palavra sai do aparelho. Nenhuma auditoria estática responde isso; a decisão de manter a opção
   ligada por padrão depende disso.
6. **Autocorreção em campo de e-mail real** (**H-2**). Confirmar com um campo
   `inputType=textEmailAddress` de terceiro (Gmail "Para:", campo de login) que `joao.` vira `joão.`.
7. **Latência do primeiro frame e das teclas** — `PERFORMANCE.md:129-138` lista o que falta medir;
   os números existentes são de JVM de desktop e de emulador x86_64.
8. **Redação de clipboard no Android 12+.** O painel pode abrir vazio se o sistema redigir o clip
   para um app sem foco (`ClipboardStore.kt:51-59` retorna em silêncio) — o usuário lê isso como
   "o teclado perdeu minha cópia".

---

## 7. O que eu faria antes de considerar pronto

1. **Fechar H-1** (caixa mista): passar `typedTrigger` em `autoExpandCommand` e em
   `onCommandChipClicked`; um teste de JVM com `/BomDia` em `CONFIRM` e em `AUTOMATIC`.
2. **Fechar H-3** (painel de comandos em campo de senha): mover a guarda de
   `SpecialKey.COMMANDS` para `togglePanel`/`onCommands` e esconder o botão da barra quando
   `!currentProfile.expansionsAllowed`. É uma linha por caminho e resolve a contradição com
   `PRIVACY.md`.
3. **Fechar H-2** (e-mail): `&& !email` em `suggestionsAllowed` (decidir `expansionsAllowed`
   separadamente) e um teste de JVM do tipo "`joao` `.` não vira `joão` em campo de e-mail".
4. **Fechar H-4** (altura do IME): dimensionar o painel de busca por
   `screenHeightDp − teclas − faixa − barra` em vez da constante de 220 dp; testar em paisagem.
5. **Fechar M-1** (corretor morto após `onDestroy`) e **M-4** (revisão atômica com a escrita): são
   correções pequenas em dois arquivos.
6. **Fechar M-2 e M-3**: dois espaços com a regra desligada, e `confirmBeforeExpand` na expansão
   automática — ambos com teste de JVM, o formato de teste que já existe e funciona.
7. **Ligar ou apagar o que está morto** (**M-5**, **L-2**, **M-6/M-7**, painel de Ferramentas): cada
   item é uma decisão do dono, não um bug com correção única. O mais barato é apagar `TOOLS` e
   `emojiEnabled`, ou terminar os dois.
8. **Corrigir a documentação da §5**, em especial `PRIVACY.md:62-64` e `:41`,
   `AUTOCORRECTION.md:163`, `PERFORMANCE.md:102-103`, `ACCESSIBILITY_VALIDATION.md:23`, `:43-44`,
   `:52`, `:133`, `USER_GUIDE.md:153` e `TEST_REPORT.md:13`. Enquanto elas estiverem assim, o
   documento mente a favor do produto em pontos que o usuário pode testar.
9. **Rodar o roteiro de `TEST_REPORT.md` §6 no Moto G47**, com os itens 1, 3, 4, 6 e 8 da §6 desta
   auditoria acrescentados (paisagem com painel aberto, e-mail, WebView, TalkBack).
10. **Ligar `StrictMode` (`detectDiskReads`/`detectDiskWrites`) numa build interna** por uma sessão
    de uso normal: é a única forma barata de provar que o carregamento assíncrono dos repositórios
    realmente tirou o disco da main thread no caminho real, e não só no código.

---

# Adendo do coordenador — o que foi feito depois desta auditoria

> Este adendo **não** faz parte da auditoria independente. Ele registra, item por item, o destino
> de cada achado do relatório acima, com o arquivo onde a correção vive. O texto da auditoria foi
> mantido intacto; onde o coordenador discorda do revisor, isso está dito como discordância.
>
> Estado final verificado em seguida: `:app:assembleDebug`, `:app:assembleRelease` e
> `:app:assembleDebugAndroidTest` compilam; **236 testes de JVM** e **14 testes de ponta a ponta**
> passam no emulador API 35 (`OK (14 tests)`).

## HIGH

| # | Achado | Destino |
|---|---|---|
| H-1 | comando em caixa mista nunca expande | **Corrigido.** `TypingEngine.expandCommandAtCursor` resolve o token real do cursor e é usado pelo chip (`ExpansorIme.onCommandChipClicked`), pela expansão automática (`autoExpandCommand`) e pelo formulário (`onConfirm`). Teste: `a command typed in mixed case still expands`. |
| H-2 | e-mail recebe sugestão e autocorreção | **Corrigido.** `FieldProfile.suggestionsAllowed` e `expansionsAllowed` passam a excluir `email`. Teste: `an email field never autocorrects the address being typed`. |
| H-3 | painel de comandos abre em campo de senha pela barra | **Corrigido no ponto único:** `KeyboardPanel.exposesUserData` + guarda em `ExpansorIme.togglePanel` (vale para a barra, a tecla e o painel Ferramentas) e o botão da barra não é desenhado nesses campos (`showCommands = … && currentProfile.expansionsAllowed`). |
| H-4 | painel de busca pede 556 dp e não cabe em paisagem | **Mitigado com cálculo, não com constante.** `ExpansorIme.typingPanelHeightDp` limita a altura do painel ao espaço que sobra na tela (`screenHeightDp − 120 dp de editor − faixa − barra − teclas`), com piso de 120 dp e teto de 220 dp. Em paisagem de 411 dp o painel cai para o piso; se ainda assim não couber, a janela do IME é ancorada embaixo e o que sai da tela é a faixa/barra, não a fileira de teclas. **Não medido em paisagem** — ver §6. |

## MEDIUM

| # | Achado | Destino |
|---|---|---|
| M-1 | corretor do sistema morre no primeiro `onDestroy` | **Corrigido:** `onDestroy` não fecha mais o `SpellCheckerHolder` (objeto de processo). |
| M-2 | segundo espaço descartado com "ponto por espaço duplo" desligado | **Corrigido:** só o espaço inserido pela pontuação inteligente é consumido (`TypingEngine.lastSpaceWasAutomatic`). |
| M-3 | `confirmBeforeExpand` ignorado na ativação automática | **Decisão explícita, sem mudança de código:** a ativação `AUTOMATIC` escolhida em Configurações prevalece sobre a confirmação por comando, porque recusar ali deixaria o token já commitado com o terminador — inexequível depois. O campo continua valendo no caminho do chip. Registrado em `TypingEngine.autoExpandCommand` e em `docs/AUTOCORRECTION.md`. |
| M-4 | revisão de gravação checada fora do lock | **Corrigido:** `AtomicFiles.writeText(file, content, isStillWanted)` avalia a condição **dentro** do lock do arquivo; os dois repositórios passam a revisão por parâmetro. |
| M-5 | `emojiEnabled` inerte | **Corrigido:** `KeyboardView.emojiKeyEnabled` remove a tecla e a largura vai para a barra de espaço (`KeyboardLayouts.bottomAlphaRow`); `toggleEmojiPanel` recusa abrir com aviso. Teste: `turning emoji off removes the key and gives its width to the space bar`. |
| M-6 | formulário de variáveis atrás de um painel | **Corrigido:** `onCommandChipClicked` fecha o painel antes de mostrar o formulário e `panelTextSink()` dá prioridade ao formulário. |
| M-7 | reaplicar tema reabria o painel e apagava a busca | **Corrigido:** `SimplePanelView.refreshColors()` (recolore e reconstrói sem tocar na busca) no lugar de `onOpen()` em `applyAppearance`. |

## LOW

| # | Achado | Destino |
|---|---|---|
| L-1 | faixa forçada cresce a janela | **Corrigido:** `ExpansorIme.stripWanted()` entra no cálculo de `keysHeightDp` e a área de conteúdo é recalculada quando a faixa aparece/some. |
| L-2 | código morto (`onDeleteWord`, `keepTypedWord`, `commandSuggestionsForCurrentToken`, `expandCommandById`) | **Aberto.** Não apaguei: são pontos de extensão documentados e um deles (`onDeleteWord`) tem teste. Fica registrado como dívida. |
| L-3 | `emojiRecentsLimit` inerte | **Corrigido:** `applyAppearance` aplica `container.emojiRepository.recentsLimit`. |
| L-4 | nenhum anúncio para leitor de tela | **Parcialmente corrigido:** `SuggestionStripView.announce()` anuncia o chip de expansão e o de desfazer, uma vez cada. O **valor digitado no formulário de variáveis** continua sem anúncio; a rota de TalkBack real segue em `TEST_REPORT.md` §6. |
| L-5 | `isAvailable()` do corretor na thread principal a cada palavra | **Corrigido:** uma consulta por sessão de campo (`ExpansorIme.spellCheckerAvailable`). |
| L-6 | shift diverge entre view e motor depois de `?123` → `ABC` | **Corrigido:** `engine.resetShift()` ao trocar de layout (`SpecialKey.ALPHA/SYMBOLS_*/NUMERIC_PAD`). |

## O que continua aberto depois deste adendo

1. **L-2** (código sem chamador de produção) — dívida de manutenção, sem efeito para o usuário.
2. **L-4 parcial** — o valor digitado no formulário de variáveis não é anunciado.
3. **TalkBack real** e **aparelho físico**: nada aqui substitui o roteiro de `TEST_REPORT.md` §6.
4. **Paisagem no aparelho**: o cálculo de H-4 é determinístico, mas o efeito de a janela do IME
   transbordar (ou ser clampada) depende da ROM e não foi medido.
5. Os pontos das revisões anteriores que dependem de teste manual (vibração, som, seletor SAF de
   backup, gestos de toque longo) continuam no roteiro do aparelho, como já estava registrado.
