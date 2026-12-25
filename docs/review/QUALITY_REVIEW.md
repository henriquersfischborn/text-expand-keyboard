# Revisão de qualidade do teclado — defeitos concretos

> **Nota de leitura (coordenação, posterior a este relatório).** O que foi corrigido desta revisão e o que ficou aberto está no adendo ao fim de [`../AUDIT_REPORT.md`](../AUDIT_REPORT.md) e em [`../TEST_REPORT.md`](../TEST_REPORT.md) §7. O texto abaixo foi preservado como foi escrito pelo revisor.

Escopo: `app/src/main/java/com/expansor/keyboard/ime/**`, `core/typing/MotorDeDigitacao.kt`,
`core/suggest/**`, `core/expansion/**`, `core/input/**`, `core/text/RegrasDeTexto.kt`, além de
`docs/KEYBOARD_DESIGN.md` e `docs/AUTOCORRECTION.md`.

Método: revisão estática do código-fonte (sem adb, emulador ou Gradle). Cada item traz o arquivo,
a linha, o sintoma e a sequência exata de toques/digitação que o produz. Onde o comportamento
depende do editor hospedeiro, isso está dito explicitamente.

Legenda: **BLOCKER** (recurso quebrado ou texto errado sempre), **HIGH** (quebra frequente ou
perda de dado possível), **MEDIUM** (quebra em situação real mas menos comum), **LOW**
(incômodo / inconsistência).

---

## 1. Correção da digitação

### B-1. A tecla de espaço insere **dois** espaços depois de qualquer pontuação final — BLOCKER

`MotorDeDigitacao.kt:250-255` (o `onPunctuation` insere o espaço automaticamente) + `MotorDeDigitacao.kt:194-204`
(o `onSpace` não percebe que já existe um espaço).

Sequência: digite `oi` → toque `.` → `oi. ` (espaço automático) → toque na barra de espaço →
`oi.  ` (dois espaços). Um terceiro toque produz três, e assim por diante. O mesmo vale para
`,` `;` `:` `!` `?` `)` `]` `}` `%` `…`.

O guarda de "espaço duplo → ponto" (`shouldTurnDoubleSpaceIntoPeriod`, `MotorDeDigitacao.kt:207-212`)
só considera `isWordChar`, então `'.'` antes do espaço nunca converte nada e o espaço extra fica.
O `onSpace` não tem nenhuma verificação de "o texto antes do cursor já termina em espaço".

### B-2. Espaço automático depois da pontuação entra no meio de e-mail, URL e número — BLOCKER

`MotorDeDigitacao.kt:236` calcula `inUrl = RegrasDeTexto.insideUrlOrEmail(contextBefore)` **antes** de a
pontuação entrar no texto; `MotorDeDigitacao.kt:250-255` insere o espaço quando `!inUrl`.

`RegrasDeTexto.insideUrlOrEmail` (`RegrasDeTexto.kt:47-55`) só reconhece um domínio que **já** termina em
`.algo`; no instante em que o usuário digita o ponto de fronteira (`ana` + `.`) a heurística ainda
é falsa.

Sequências reais:
* Campo de e-mail (o layout tem tecla `@` dedicada, `LayoutsDoTeclado.kt:118-122`): digite
  `ana` `.` `silva` `.` `com` → o campo recebe `ana. silva. com`.
* Campo de URL (tecla `/` dedicada): `site` `.` `com` → `site. com`.
* Qualquer campo de texto: `3` `.` `14` → `3. 14`; `www` `.` `site` → `www. site`.

### H-1. Shift e caps lock nunca atualizam o desenho do teclado — HIGH

`VistaDoTeclado.kt:174-181`: `definirShift()` grava os campos e chama apenas `invalidate()`. Os rótulos
vêm de `DefinicaoDeTecla.label`, gerados em `LayoutsDoTeclado.alpha(shifted = …)` durante `rebuild()`
(`VistaDoTeclado.kt:190-202`), e nada reconstrói o layout quando o shift muda
(`TecladoExpansor.kt:530-532` é o único chamador).

Sequência: abra um campo de texto (a capitalização automática já liga o shift) → as teclas estão
minúsculas e o ícone de ⇧ está normal → digite `b` → sai `B`. Toque em ⇧ → continua tudo
minúsculo → digite `a` → sai `A`. Com caps lock só o ícone muda (`drawKey` → `iconFor`,
`VistaDoTeclado.kt:335`), os rótulos e o preview (`VistaDoTeclado.kt:348`) continuam minúsculos.
As descrições de acessibilidade (`descreverTecla`, `VistaDoTeclado.kt:829-852`) também continuam
"Tecla b" com o shift ligado.

### H-2. Mover o cursor descarta a palavra em composição sem `finishComposingText()` — HIGH

`MotorDeDigitacao.kt:362-376` chama `resetComposing()` (`MotorDeDigitacao.kt:133-136`), que só limpa o
`StringBuilder` e o cursor esperado. O caminho equivalente do backspace
(`MotorDeDigitacao.kt:287-292`) chama `session.finishComposingText()`; aqui não.

Sequência: digite `casa` (fica na região de composição, sublinhada) → página de símbolos 2 (ou
arraste na barra de espaço) → toque `<` → toque `x`. O motor esqueceu `casa`, mas o editor
continua com a região de composição ativa; em editores que não a encerram ao mover a seleção por
`KEYCODE_DPAD_*` (Chrome/WebView são os casos conhecidos), o `setComposingText("x")` seguinte
**substitui a palavra inteira**: o campo passa de `casa` para `x`. O mesmo ocorre com o arrasto
na barra de espaço, que dispara `moveCursor` a cada 9 dp.

### H-3. Backspace contínuo apaga um caractere a mais ao soltar — HIGH (perda de 1 caractere)

`VistaDoTeclado.kt:443-456` agenda a repetição; `resolvePointerUp` (`VistaDoTeclado.kt:559`) chama
`commitKey`, que dispara **mais um** `BACKSPACE` no fim do toque, além dos que a repetição já
executou.

Sequência: segure ⌫ por 1 s sobre `bom dia` → o campo chega a `b` durante a repetição e vira ``
(ou apaga o caractere anterior, se houver texto antes) ao soltar. O usuário não tem como prever
esse caractere extra.

### M-1. `shiftPressed` não é limpo por símbolo nem por pontuação — MEDIUM

`typeSymbol` (`MotorDeDigitacao.kt:153-164`) e `onPunctuation` (`MotorDeDigitacao.kt:233-259`) não zeram
`shiftPressed`, ao contrário de `typeCharacter` (`MotorDeDigitacao.kt:147`).

Sequência: toque ⇧ → toque `,` → toque `a` → sai `A`. O shift continua armado por tempo
indeterminado, sem nenhuma indicação visual (ver H-1).

### M-2. A autocorreção feita na pontuação não pode ser desfeita, e o chip de desfazer fica morto — MEDIUM

`MotorDeDigitacao.kt:257` zera `lastCorrection` no fim de `onPunctuation`, mas
`listener.onCorrectionApplied` já foi disparado em `commitComposingWord` (`MotorDeDigitacao.kt:604`),
o que liga `undoAvailable` em `TecladoExpansor.kt:534-537`.

Sequência: digite `nao` → toque `,` → o campo vira `não, ` e o chip "Desfazer correção" aparece
por um instante → toque no chip → `undoLastCorrection()` retorna `false` (`MotorDeDigitacao.kt:543-546`)
e nada acontece. O ⌫ seguinte também não desfaz (o registro já foi zerado).

### L-1. Toque longo em acento sem arrastar escolhe um acento por oscilação do dedo — LOW

`VistaDoTeclado.kt:476-483`: qualquer `ACTION_MOVE` com o popup aberto recalcula
`popupSelected` por `(x - popupRect.left) / itemWidth`, mesmo que o dedo não tenha saído da tecla.

Sequência: segure `o` 400 ms e solte sem mover → normalmente sai `ô` (item central) em vez de `o`.

### L-2. Popup de acento pode ser coberto por um segundo dedo — LOW

`keyIndexAt` (`VistaDoTeclado.kt:682-695`) não considera o popup, que é desenhado sobre a linha de
cima (`computePopupRect`, `VistaDoTeclado.kt:647-657`).

Sequência: segure `e` (popup aberto) → toque com outro dedo na área do popup → o caractere da
tecla **por baixo** é inserido.

---

## 2. Expansão de texto

### B-3. O modo `CommandActivation.AUTOMATIC` nunca expande — BLOCKER

`MotorDeDigitacao.kt:173-186`: a expansão automática exige `composing.isEmpty()`. Mas o prefixo é
digitado por `typeSymbol` (não é letra nem pontuação — `TecladoExpansor.kt:381-390`,
`TecladoExpansor.kt:394-396`) e as letras do gatilho vão para a região de composição, então
`composing` **nunca** está vazio quando o usuário termina de digitar o gatilho.

Sequência: Configurações → Comandos → ativação "Automática"; digite `/bomdia` e espaço → o campo
recebe `/bomdia ` e nenhuma expansão. Depois do espaço o token deixa de ser detectável
(`CommandTokenDetector.detect` exige o token colado ao cursor), então o comando não pode mais ser
expandido nem pelo chip.

Só funcionaria com gatilhos compostos apenas de dígitos/símbolos (que nunca entram em composição).

Observação relacionada: `onPunctuation` (`MotorDeDigitacao.kt:233`) e `onEnter` (`MotorDeDigitacao.kt:214`)
nunca tentam expansão em nenhum modo, embora a documentação descreva
"seguido de espaço/pontuação/enter" (`Configuracoes.kt:56`).

### H-4. O chip de comando favorito, durante um token, insere lixo — HIGH

`TecladoExpansor.kt:575-579`: quando a faixa está vazia e não há comando pendente, ela mostra os
comandos favoritos. `MotorDeDigitacao.refresh()` (`MotorDeDigitacao.kt:389-393`) devolve lista vazia
justamente enquanto o usuário digita um token de comando.

Sequência: digite `/bo` (a faixa mostra o chip `/bomdia`, que é favorito) → toque no chip →
`applySuggestion` (`MotorDeDigitacao.kt:533-538`) cai em `insertExpansion`, que **não substitui** o
token: `MotorDeDigitacao.kt:488-492` confirma a composição (`/bo`) e concatena a expansão. O campo
recebe `/boBom dia!`.

O caminho correto (`expandCommand`, que substitui o token) só é usado pelo chip exato.

### H-5. Em campo sensível/numérico/URI o painel de comandos fecha sem inserir nada e sem avisar — HIGH

`TecladoExpansor.kt:742-752` fecha o painel **antes** de chamar `insertExpansion`, que recusa em
`MotorDeDigitacao.kt:485` quando `editor.expansionsAllowed` é falso (`PerfilDoCampo.kt:31`).

Sequência: campo de senha → abra o painel de comandos → toque em um comando → o painel fecha, o
campo continua vazio, nenhuma mensagem.

### M-3. `expandCommand` apaga texto com região de composição ativa e sem `finishComposingText()` — MEDIUM

`MotorDeDigitacao.kt:464-472`: `deleteBeforeCodePoints` → `deleteSurroundingTextInCodePoints` é
chamado enquanto o gatilho ainda está em composição (é justamente o caso normal: `/bomdia` com
`bomdia` em composição). Em editores que ignoram `deleteSurroundingText` durante a composição, o
`commitText(rendered)` seguinte duplica o texto. O caminho do backspace já chama
`finishComposingText()`; este não.

Sequência: num campo de navegador (WebView) digite `/bomdia` e toque no chip de expansão.

### M-4. O guarda de "cursor mudou" não cobre o caso de o campo ter mudado com o formulário aberto — MEDIUM

`TecladoExpansor.onConfirm` (`TecladoExpansor.kt:632-646`) usa `pendingVariableReplacesToken`. Se o
usuário troca de campo com o formulário aberto, `onStartInput` fecha o formulário
(`TecladoExpansor.kt:177`) mas o token digitado fica no campo antigo — comportamento aceitável — e,
se o usuário volta ao campo antigo e reabre o comando, `expandCommand` volta a validar o texto,
o que é correto. Sem defeito aqui; registrado apenas porque o fluxo `pendingVariableReplacesToken
= false` (painel de comandos, `TecladoExpansor.kt:749`) usa `insertExpansion`, **sem nenhum guarda**:
o texto é inserido na posição atual do cursor, que pode ter sido movida depois que o painel foi
aberto.

### M-5. Valor digitado vazio volta ao padrão — MEDIUM

`VariableParser.kt:117-120`: `!provided.isNullOrEmpty()`; e `VistaDoFormularioDeVariaveis.kt:176-181` omite
chaves vazias do payload.

Sequência: comando com `{{nome=Ana}}` → abra o formulário → apague `Ana` com ⌫ → o botão de
confirmar fica desabilitado (`canConfirm`, `VistaDoFormularioDeVariaveis.kt:172`) e, se confirmado, sai `Ana`
de novo. Não há como produzir um valor vazio.

### L-3. `MotorDeDigitacao.isTypingCommand` trata gatilho com acento como comando — LOW

`CommandTokenDetector.isTriggerChar` (`CommandMatcher.kt:63-64`) aceita qualquer letra, inclusive
acentuada, mas `TriggerValidator.ALLOWED` (`TriggerValidator.kt:20`) só aceita `a-z0-9_-`.

Sequência: digite `/não` → `commandIndex.exact("não")` é `null`, mas `isTypingCommand` é `true` e
a faixa de sugestões fica vazia durante toda a palavra.

### L-4. A faixa "lista comandos por prefixo" não existe — LOW (documentação vs código)

`docs/AUTOCORRECTION.md:93-94` promete que, ao digitar o prefixo, a faixa lista comandos por
prefixo do gatilho. `MotorDeDigitacao.commandSuggestionsForCurrentToken` (`MotorDeDigitacao.kt:428-431`)
não tem nenhum chamador e `refresh()` devolve lista vazia durante o token.

---

## 3. Interação (toques perdidos, teclado travado, painéis)

### B-4. A pesquisa dos painéis de emoji e de comandos é impossível de usar — BLOCKER

`TecladoExpansor.kt:717-719`: ao abrir qualquer painel, `keyboardView.visibility = GONE` e
`interactive = false`. O painel ocupa toda a área (`contentFrame`, `TecladoExpansor.kt:284-302`). Mas
o campo de busca desses painéis é alimentado **pelas teclas do teclado**, via `DestinoDeTextoDoPainel`
(`PainelDoTeclado.kt:44-51`, `ListPanels.kt:268-276`, `VistaDoPainelDeEmoji.kt:409-419`) — e o próprio
KDoc de `DestinoDeTextoDoPainel` afirma "the IME keeps the keyboard visible and routes every key here".

Sequências:
* Tecla 😊 → toque no campo "Buscar emoji" → o campo ganha um cursor `|`
  (`VistaDoPainelDeEmoji.refreshSearchField`, `VistaDoPainelDeEmoji.kt:304-321`) → não existe nenhuma tecla na
  tela: é impossível digitar o filtro. A única saída é tocar em uma aba ou em ✕.
* Barra de ferramentas → painel de comandos → toque no campo de busca
  (`ListPanels.kt:199-210`) → mesma coisa.

Consequência secundária: todo o protocolo `DestinoDeTextoDoPainel` para painéis (backspace, enter, setas)
é código morto; só o formulário de variáveis (que fica **acima** das teclas, `TecladoExpansor.kt:275-282`)
realmente recebe teclas.

### H-6. Inserir um emoji fecha o painel — HIGH

`VistaDoPainelDeEmoji.pickEmoji` (`VistaDoPainelDeEmoji.kt:383-392`) emite `PanelEvent.InsertText`, e
`TecladoExpansor.handlePanelEvent` (`TecladoExpansor.kt:737-740`) insere **e** chama `closePanel()`.

Sequência: 😊 → toque em 👍 → o emoji entra e o teclado volta para as letras. Para o segundo
emoji é preciso tocar em 😊 de novo. Inserir três emojis = três aberturas de painel.

### H-7. Duas entradas do painel Ferramentas não fazem nada — HIGH

`ListPanels.kt:369-370`: as entradas "Área de transferência" e "Emoji" chamam
`PanelEvent.ClosePanel`, ou seja, apenas fecham o painel.

Sequência: barra de ferramentas → "Ferramentas" → "Emoji" → o painel fecha e voltam as letras
(esperado: abrir o painel de emojis). O mesmo para a área de transferência.

### M-6. Back fecha o teclado em vez do painel — MEDIUM

Não há `onKeyDown`/`onBackPressed` em `TecladoExpansor`. Com um painel aberto, o Back do sistema
esconde o teclado inteiro (e o painel volta a "fechado" só na próxima abertura), em vez de
voltar às teclas.

### M-7. O histórico da área de transferência é lido a cada exibição do teclado — MEDIUM

`TecladoExpansor.kt:200` chama `container.clipboardStore.startWatching()` em `onStartInputView`, e
`ClipboardStore.startWatching` (`ClipboardStore.kt:35-42`) chama `captureCurrent()` na hora — ou
seja, o clipboard é lido mesmo quando o usuário nunca abre o painel. O KDoc do próprio arquivo
(`ClipboardStore.kt:18-24`) e o `PRIVACY.md` dizem "somente quando o usuário pede o painel".

### M-8. Chips de comando favorito em campo de senha são controles mortos — MEDIUM

`TecladoExpansor.renderStrip` (`TecladoExpansor.kt:575-579`) mostra favoritos sempre que a faixa está
vazia, e `MotorDeDigitacao.refresh()` devolve vazio em campo seguro (`MotorDeDigitacao.kt:394-397`).

Sequência: campo de senha → a faixa mostra `/bomdia`, `/ola` → toque → `insertExpansion` recusa
em `MotorDeDigitacao.kt:485` e nada acontece. Além de morto, o chip expõe os nomes dos comandos do
usuário na tela de um campo sensível.

### L-5. Rótulos fixos em português num teclado com UI em inglês — LOW

* `ListPanels.kt:310`: `text = "Limpar"` (string literal, sem recurso).
* `LayoutsDoTeclado.kt:204-210`: "Buscar", "Enviar", "OK", "Próximo", "Ir" na tecla enter.

Com `Language.EN` a tecla enter continua dizendo "Buscar" e o botão da área de transferência
continua "Limpar".

### L-6. `onDeleteWord` não está ligado a nada — LOW

`MotorDeDigitacao.kt:298-316` documenta "long-press backspace", mas o toque longo em ⌫
(`VistaDoTeclado.kt:443-456`) repete `onBackspace`. O único chamador de `onDeleteWord` é um teste.
Além disso, quando há palavra em composição o método apaga **um** caractere, não a palavra
(`MotorDeDigitacao.kt:302-307`), o que não corresponde ao nome nem ao KDoc.

---

## 4. Alcançabilidade por leitor de tela

### M-9. Não há como trocar o idioma pelo TalkBack — MEDIUM

`SpecialKey.LANGUAGE` só é produzido pelo toque longo na barra de espaço
(`VistaDoTeclado.kt:610-617`), e a barra de espaço não tem `alternates`
(`LayoutsDoTeclado.kt:128`), então `ACTION_LONG_CLICK` retorna `false` para ela
(`VistaDoTeclado.kt:796-804`). Um usuário de TalkBack não consegue trocar pt-BR ↔ inglês em lugar
nenhum do teclado.

### M-10. O popup de acentos só existe durante o toque físico — MEDIUM

`getVisibleVirtualViews` (`VistaDoTeclado.kt:719-729`) publica os itens do popup apenas enquanto
`popupItems` não está vazio, e `popupItems` só é preenchido por `fireLongPress`
(`VistaDoTeclado.kt:605-629`), disparado por um `Runnable` de toque. O caminho de acessibilidade
(`ACTION_LONG_CLICK`) insere direto o primeiro acento (`VistaDoTeclado.kt:796-804`) e **nunca abre o
popup**, logo as variantes além da primeira (`ã` vs `á`, `ç` vs `ć`) são inalcançáveis com leitor
de tela, e não há ação de "próxima variante".

### M-11. As teclas não anunciam o estado de shift/caps — MEDIUM

`descreverTecla` (`VistaDoTeclado.kt:829-852`) usa `key.label` (sempre minúsculo, ver H-1) e só
diferencia o shift pelo caps lock. Além disso nenhum nó publica `isSelected`/`isChecked`, então o
leitor de tela não tem como informar "maiúsculas ativadas".

### M-12. Chips da faixa e botões do formulário sem ação de clique explícita acessível — MEDIUM

`VistaDaFaixaDeSugestoes.ChipText` (`VistaDaFaixaDeSugestoes.kt:130-161`) é `isFocusable = false` e o
`contentDescription` só é preenchido em `show()`; com re-render a cada tecla, o nó é recriado com
texto diferente e o foco do leitor de tela se perde no meio da leitura. `VistaDoFormularioDeVariaveis`
(`VistaDoFormularioDeVariaveis.kt:139-153`) usa `TextView` com `isClickable = true` mas sem
`contentDescription` nem indicação de que o chip representa uma variável editável — o leitor lê
apenas `nome: valor|`.

---

## 5. Observações de contrato entre documentação e código (sem severidade própria)

* `KeyboardDesign.md:160` diz "ponto por toque duplo no espaço: dois toques em sequência, com
  espaço simples anterior" — o código aceita qualquer espaço anterior a um caractere de palavra,
  inclusive o espaço inserido automaticamente depois de `!`, `?`, `,`; combinado com B-1 é o que
  produz `oi!  ` (dois espaços) em vez de `oi! `.
* `AUTOCORRECTION.md:74-76` promete "o primeiro toque em ⌫ depois da correção restaura o que foi
  digitado" — verdadeiro só quando a correção veio de espaço ou de enter; na pontuação o registro
  é descartado (M-2).
* `TEST_REPORT.md:109-111` registra que a **busca** do painel de emojis nunca foi exercitada; é
  exatamente o caminho quebrado em B-4.
