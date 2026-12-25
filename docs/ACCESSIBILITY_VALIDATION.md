# Acessibilidade e independência de serviço de acessibilidade

Duas exigências diferentes, que costumam ser confundidas:

1. **O teclado não pode depender de serviço de acessibilidade para funcionar.** Ele é um
   `InputMethodService` — o mesmo tipo de app que o Gboard. Nada no produto usa
   `AccessibilityService`.
2. **O teclado precisa ser usável por quem usa TalkBack.** Um teclado desenhado com `Canvas` não
   expõe nós de acessibilidade "de graça"; é preciso publicá-los.

Este documento mostra o que foi verificado no emulador, com que evidência, e o que ainda falta.

---

## 1. Independência (requisito do dono do projeto)

Verificado por inspeção do `AndroidManifest.xml` do APK final:

```xml
<uses-permission android:name="android.permission.VIBRATE" />
```

* **Uma única permissão**: `VIBRATE` (retorno tátil). Não há `INTERNET`, `RECORD_AUDIO`,
  `READ_SMS`, nada de acessibilidade.
* **Nenhum** `<service>` com `android.accessibilityservice.AccessibilityService`, nenhuma
  referência a `AccessibilityService`, `AccessibilityNodeInfo` de serviço, `BIND_ACCESSIBILITY`
  ou `Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES` em `app/src/main` ou `app/src/debug`
  (busca textual no repositório inteiro).
* O serviço declarado é:

  ```xml
  <service android:name=".ime.TecladoExpansor"
           android:permission="android.permission.BIND_INPUT_METHOD">
      <intent-filter><action android:name="android.view.InputMethod"/></intent-filter>
      <meta-data android:name="android.view.im" android:resource="@xml/method"/>
  </service>
  ```

* **Verificado em execução**: com o teclado habilitado apenas por
  `adb shell ime enable com.expansor.keyboard/.ime.TecladoExpansor`, o teclado aparece, digita e
  expande comandos com **todos** os serviços de acessibilidade desligados no emulador.

> Consequência prática: no Moto G47, onde o dono do projeto não consegue habilitar serviços de
> acessibilidade de terceiros, o Expansor funciona exatamente igual.

---

## 2. O teclado para quem usa TalkBack

`VistaDoTeclado` é uma única `View` desenhada com `Canvas`. Ela registra um
`ExploreByTouchHelper` (`ViewCompat.setAccessibilityDelegate`) e publica **um nó virtual por
tecla**, com descrição, limites, estado e ações.

### 2.1 Evidência medida no emulador (API 35)

Um teste de diagnóstico (`app/src/androidTest/.../e2e/TesteDeAcessibilidade.kt`) percorre a árvore de
acessibilidade de todas as janelas com o teclado aberto. Trecho real do resultado
(comando no fim deste documento):

```
── window type=2 pkg=com.expansor.keyboard.debug bounds=Rect(0, 1458 - 1080, 2340)
  android.view.View desc='' bounds=Rect(0, 1752 - 1080, 2340) visible=true children=44
    android.widget.Button desc='Key 1' bounds=Rect(23, 1775 - 116, 1869) visible=true
    android.widget.Button desc='Key 2' bounds=Rect(128, 1775 - 220, 1869) visible=true
    …
    android.widget.Button desc='Key a' bounds=Rect(75, 1999 - 168, 2093) visible=true
    …
  android.view.View desc='Commands'        bounds=Rect(0, 1663 - 270, 1752)
  android.view.View desc='Open the Expansor app'
  android.view.View desc='Expansor settings'
  android.view.View desc='Clipboard'
```

* **44 nós** para as teclas visíveis (as teclas espaçadoras de alinhamento são omitidas de
  propósito: não são alvos).
* Cada nó tem **limites reais** (`bounds`), é `clickable`, `focusable`, `enabled` e carrega
  `ACTION_CLICK`; teclas com acentos carregam também `ACTION_LONG_CLICK`.
* A barra de ícones publica um nó por botão com descrição em linguagem natural
  ("Configurações do Expansor", "Abrir o aplicativo Expansor", "Área de transferência",
  "Comandos", "Digitação por voz").
* A descrição de cada tecla vem de recursos de string (`values/strings_keys.xml` e o espelho
  `values-en/strings_keys.xml`), portanto o teclado **fala o idioma do aparelho**: "Tecla b" em
  português, "Key b" em inglês. Um teste de ponta a ponta verifica isso indiretamente: ele lê as
  descrições do próprio app e só encontra as teclas porque elas existem.

Título das descrições de teclas especiais (todas mapeadas em `VistaDoTeclado.descreverTecla`):

| Tecla | Descrição (pt) |
|---|---|
| caractere | `Tecla %s` |
| shift / caps | `Maiúsculas` / `Caps lock ativado` |
| apagar | `Apagar` |
| espaço | `Espaço` |
| enter | `Enter` |
| símbolos / letras | `Números e símbolos` / `Letras` |
| mais símbolos | `Mais símbolos` |
| teclado numérico | `Teclado numérico` |
| cursor | `Mover o cursor para a esquerda/direita` |
| emoji | `Emojis` |
| idioma | `Trocar idioma` |
| desfazer correção | `Desfazer correção` |

### 2.2 Popup de acentos

Ao segurar `a`, o popup de acentos é desenhado no `Canvas`. Enquanto ele está aberto,
`getVisibleVirtualViews` devolve **os itens do popup em vez das teclas** (as teclas estão
cobertas) e cada item recebe descrição igual ao próprio caractere (`ã`, `á`, …), com limites
individuais e `ACTION_CLICK`.

**Como isso foi provado (e o que mudou na revisão).** Uma versão anterior deste documento dizia
que o teste `toqueLongoExpoeAsOpcoesDeAcento` "encontra o nó `ã`"; a revisão de acessibilidade
mostrou que essa afirmação não se sustentava do jeito que estava escrita — a leitura por
`UiDevice` não via os nós do popup. O teste foi reescrito para ler a árvore **pelo serviço de
acessibilidade** (`UiAutomation`, a mesma árvore que o TalkBack recebe), com o dedo mantido
pressionado por eventos de ponteiro injetados. Ele agora verifica que, durante o toque longo,
existe um nó com um caractere acentuado da tecla, em qualquer caixa (`Á`, `À`, `Â`, `Ã`, `Ä`,
`Å`), e passa em dispositivo real (`TesteDePontaAPontaDoTeclado`, 14 testes verdes).

Além disso, o `ACTION_LONG_CLICK` de uma tecla com acentos **abre o popup** (antes ele inseria
direto o primeiro acento, o que tornava as demais variantes inalcançáveis por leitor de tela).
`ACTION_LONG_CLICK` na barra de espaço alterna o idioma — antes esse caminho não existia e trocar
pt-BR ↔ inglês exigia um gesto físico na barra de espaço.

### 2.3 Resto da interface

* **Faixa de sugestões**: os chips são `TextView` com `contentDescription` igual ao rótulo e
  `isFocusable = true`, portanto alcançáveis e ativáveis por leitor de tela. (Também foram a
  origem de um bug real: um `limpar()` removia o listener de clique e os chips paravam de
  responder — corrigido, ver `TEST_REPORT.md` §4.)
* **Shift e caps lock**: o nó da tecla de shift publica `isSelected`/`isChecked`, e os rótulos
  das teclas passam a ser desenhados na caixa correta (o teclado era redesenhado sem atualizar as
  letras — corrigido em `VistaDoTeclado.definirShift`).
* **Painéis** (comandos, área de transferência, ferramentas, variáveis): são views normais
  (`TextView`/`LinearLayout`), portanto expostas pelo framework.
* **Busca dentro de painéis**: um painel que precisa de texto (busca de emoji, busca de comando)
  **mantém as teclas na tela**, abaixo dele (`TecladoExpansor.aplicarLayoutDoPainel`). Todo caractere vai
  para o painel via `DestinoDeTextoDoPainel` e nunca para o app de destino. Antes, o teclado ficava
  invisível com o painel aberto e o campo de busca era impossível de usar — o defeito que a
  revisão de acessibilidade classificou como bloqueador.
* **Painel de emojis**: a grade é desenhada em `Canvas` e publica nós virtuais próprios
  (`ExploreByTouchHelper` dentro de `VistaDoPainelDeEmoji`), com um nó por emoji visível.
* **Formulário de variáveis**: rótulos e chips são views normais; o campo é um `TextView`
  editável por teclado (nunca um `EditText`, que não receberia teclas dentro da janela do IME).

---

## 3. Como reproduzir a verificação

```bash
# 1. instalar e selecionar o teclado
adb install -r app/build/outputs/apk/debug/app-debug.apk
adb shell ime enable com.expansor.keyboard.debug/com.expansor.keyboard.ime.TecladoExpansor
adb shell ime set    com.expansor.keyboard.debug/com.expansor.keyboard.ime.TecladoExpansor

# 2. despejar a árvore de acessibilidade de todas as janelas (logcat, tag A11YPROBE)
adb shell am instrument -w -e class com.expansor.keyboard.e2e.TesteDeAcessibilidade#despejarArvoreDeJanelas \
  com.expansor.keyboard.debug.test/androidx.test.runner.AndroidJUnitRunner
adb logcat -d -s A11YPROBE

# 3. conferir que o TalkBack navega e que cada tecla é anunciada
#    (no aparelho: Configurações → Acessibilidade → TalkBack)
```

> Nota metodológica: `adb shell uiautomator dump` **não** serve para isso. Ele despeja apenas a
> janela ativa (o app em primeiro plano), e a janela do IME nunca é a ativa — foi por isso que a
> primeira tentativa de verificação "não encontrou nenhuma tecla" mesmo com tudo certo. A
> verificação correta percorre todas as janelas via `UiAutomation`, que é o que o
> `TesteDeAcessibilidade` faz.

---

## 4. Limites conhecidos (honestos)

* **TalkBack não foi executado** nesta validação (o emulador não tinha o TalkBack ativado). O que
  está provado é que os nós existem, com descrição, limites e ações — inclusive dentro do popup
  de acentos, lidos pela árvore do serviço de acessibilidade (`UiAutomation`) e não por
  `UiDevice`. O teste com o leitor de tela de verdade está no roteiro do aparelho
  (`TEST_REPORT.md` §6, passo 8).
* A **ordem de foco** entre teclas segue a ordem de criação dos nós (linha a linha). Não foi
  testada com foco por gesto do TalkBack.
* O popup de acentos tem foco próprio; a exploração por toque funciona, mas não há teste de
  navegação por gesto dentro dele.
* A **busca de emoji** agora é exercitada por um teste de ponta a ponta
  (`buscaDeEmojiEAEditavelENuncaVazaParaOApp`): abre o painel, toca na busca, digita três
  letras e confirma que o campo do app continua vazio antes de escolher o emoji. O que falta é a
  mesma prova com o TalkBack ligado.
* **Altura da janela**: com um painel de busca aberto a janela do IME cresce a altura das teclas
  + 220 dp. Em telas muito baixas (paisagem de aparelho pequeno) isso pode deixar pouco espaço
  para o campo de texto; o comportamento foi medido apenas no emulador 1080×2340 (420 dpi).
