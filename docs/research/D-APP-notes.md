# D-APP — aplicativo de gerenciamento do Expansor

Notas de implementação do app normal (Compose) que administra o teclado: telas, modelo de
navegação, formato de backup e o que foi verificado de fato no emulador.

Escopo de arquivos deste agente:

```
core/backup/BackupModels.kt      resultados e modos de importação
core/backup/BackupCodec.kt       codec JSON puro (JVM-testável)
core/backup/BackupService.kt     IO via ContentResolver (SAF)
ui/AtividadePrincipal.kt               atividade única + shell Compose
ui/Navigation.kt                 Screen + Navigator (pilha com rememberSaveable)
ui/BuscaDeTexto.kt                 busca sem acento e sem caixa
ui/ImeStatus.kt                  leitura do estado real do IME no sistema
ui/components/AppComponents.kt   blocos de UI reutilizáveis
ui/theme/{Theme,Type}.kt         Material 3 derivado de AccentPalette
ui/screens/*.kt                  as seis telas
ui/viewmodel/*.kt                ViewModels (Application -> ContainerDoApp)
res/values/strings_ui.xml        pt-BR (default)
res/values-en/strings_ui.xml     inglês (espelho, mesmas 232 chaves)
res/drawable/ic_app_*.xml        ícones próprios (nenhum pacote de ícones extra)
test/.../BackupCodecTest.kt      30 testes do codec
```

## 1. Inventário de telas

| Tela | Arquivo | Conteúdo |
|---|---|---|
| Status / Início | `ui/screens/HomeScreen.kt` | cartão de estado do IME (instalado / ativado / em uso), botões "Ativar nas configurações" (`ACTION_INPUT_METHOD_SETTINGS`) e "Escolher teclado" (`InputMethodManager.showInputMethodPicker`), contadores (comandos, ativos, palavras), entradas para Comandos, Ajustes, Dicionário, Backup e Como usar, aviso de privacidade |
| Lista de comandos | `ui/screens/CommandListScreen.kt` | busca (nome/gatilho/texto, sem acento e sem caixa), gatilho em chip monoespaçado `/bomdia`, nome, prévia do texto, switch de ativo, estrela de favorito, menu (editar / duplicar / excluir com confirmação), FAB, estados vazios, contadores |
| Editor | `ui/screens/CommandEditScreen.kt` | nome, gatilho com prefixo visível e validação ao vivo pelo `TriggerValidator`, corpo multilinha, barra de chips que insere `{{nome}} {{data}} {{hora}} {{ano}} {{dia_semana}}` **no cursor**, prévia ao vivo com `VariableParser.render`, botão "Testar" (diálogo, não envia nada), três switches (ativo, favorito, confirmar), erros inline, bloqueio de gatilho duplicado |
| Ajustes | `ui/screens/SettingsScreen.kt` | todos os campos de `Configuracoes`: tema, paleta de destaque (com bolinha da cor real), altura do teclado (5 presets + barra proporcional de prévia), linha de números, bordas, prévia da tecla, faixa de sugestões, vibração + intensidade (1–4), som, ponto com dois espaços, espaço move cursor, maiúscula automática, pontuação inteligente, idioma, bilíngue, sugestões, próxima palavra, autocorreção + nível, aprendizado de palavras, corretor do sistema, prefixo (1–2 caracteres, validado), ativação, sugestão de comandos, botão de comandos, emojis + limite de recentes, área de transferência, voz. Cada linha tem uma explicação de uma linha |
| Dicionário pessoal | `ui/screens/DictionaryScreen.kt` | lista, adicionar, remover, busca, contagem, explicação "nunca sai do aparelho" |
| Backup | `ui/screens/BackupScreen.kt` | exportar (`CreateDocument`), importar (`OpenDocument`), modo Mesclar/Substituir com descrição do que cada um faz, confirmação antes de substituir, snackbar de resultado, diálogo com o motivo exato da recusa, aviso de que nada vai para a nuvem |
| Onboarding | `ui/screens/OnboardingScreen.kt` | 5 passos, barra de progresso, estado **real** de ativado/selecionado, botões que abrem as telas do Android, "Pular", grava `onboardingCompleted` |

Telas de sistema abertas: `Configuracoes.ACTION_INPUT_METHOD_SETTINGS` e o seletor do próprio
`InputMethodManager` (um app não pode escolher o IME por conta própria).

## 2. Modelo de navegação

Sem `navigation-compose` (não é dependência do projeto e não precisamos dela):

* `sealed interface Screen` com sete destinos (`Home`, `Commands`, `CommandEdit`, `Configuracoes`,
  `Dictionary`, `Backup`, `Onboarding`);
* `class Navigator` guarda um `SnapshotStateList<Screen>`; `current`/`canGoBack` são lidos
  dentro do Compose, então a recomposição acontece exatamente quando a pilha muda;
* persistência: `listSaver` serializa a pilha em chaves de texto
  (`home`, `commands`, `edit:<sessão>:<id>`, …) dentro de `rememberSaveable`, o que sobrevive
  a rotação e morte de processo;
* voltar: `BackHandler(enabled = navigator.canGoBack)`; na Home o botão volta a fechar o app;
* `CommandEdit` carrega um token de sessão (`System.nanoTime()` no momento do push). O
  `CommandEditViewModel` é criado com `viewModel(key = "edit:<sessão>")`, então sair e entrar de
  novo abre um formulário limpo, enquanto girar a tela mantém o ViewModel e o que estava
  digitado;
* o teclado abre o app em uma tela específica via `AtividadePrincipal.EXTRA_SCREEN`
  (`settings`, `commands`, `backup`, `dictionary`, `onboarding`), lido no `onCreate` (só quando
  `savedInstanceState == null`) e no `onNewIntent`, e consumido uma única vez.

ViewModels: `AndroidViewModel` que lê `(application as AplicativoExpansor).container` — nenhuma
injeção nova. Todos os estados vêm dos `StateFlow` dos repositórios, ou seja, o que a tela
mostra é o que o teclado usa.

## 3. Formato de backup

Arquivo único, texto JSON UTF-8, gerado por `BackupCodec.encode`:

```json
{
  "format": "expansor-backup",
  "version": 1,
  "exportedAt": 1767225600000,
  "appVersion": "1.0.0",
  "commands": [
    { "id": "…", "trigger": "bomdia", "name": "Bom dia", "body": "Olá, {{nome}}!",
      "description": "", "enabled": true, "favorite": false,
      "confirmBeforeExpand": true, "createdAt": 0, "updatedAt": 0 }
  ],
  "settings": { "themeMode": "SYSTEM", "accent": "MINT", "…": "…" },
  "personalDictionary": ["expansor", "henrique"]
}
```

Regras de leitura (todas cobertas por teste):

* **tamanho**: recusado acima de 5 MiB (5 242 880 bytes) antes de qualquer alocação grande —
  a leitura é incremental e aborta ao passar do limite; erro `TOO_LARGE`;
* **vazio**: `EMPTY_FILE`;
* **não é JSON**: `NOT_JSON`; **JSON que não é objeto** (lista, string, número): `WRONG_SHAPE`;
* **sem `version`** ou com `version` que não é inteiro: `WRONG_SHAPE`;
* **versão maior que a suportada**: `UNSUPPORTED_VERSION` — recusamos em vez de importar pela
  metade e perder campos que não sabemos ler;
* **sem conteúdo** (nenhum de `commands`/`settings`/`personalDictionary`): `NO_CONTENT`;
* **compatibilidade para frente**: `ignoreUnknownKeys` (campos novos de uma versão futura são
  ignorados) e `coerceInputValues` (valor de enum desconhecido volta ao padrão);
* **compatibilidade para trás**: todo campo tem default e um `commands.json` puro
  (`version` + `commands`) é aceito como backup — dá para importar o arquivo interno sem
  conversão;
* **comandos**: cada item é decodificado isoladamente; um item ilegível, com gatilho inválido
  ou com gatilho repetido dentro do arquivo é **ignorado** e contado em `skipped`, sem perder
  o resto do arquivo. O gatilho passa pelo mesmo `TriggerValidator` do editor (minúsculo, sem
  prefixo, `a-z 0-9 _ -`, 1..32) — logo, o que o import aceita é exatamente o que o teclado
  sabe expandir;
* **dicionário**: palavras de 2 a 40 caracteres, sem espaço, com ao menos uma letra,
  deduplicadas sem diferenciar caixa;
* **`settings`** ilegível vira `null` (mantém os ajustes atuais) em vez de derrubar o import.

Modos de importação:

* **Mesclar** (`MERGE`): comandos novos ganham `id` novo e são somados aos existentes;
  comandos/palavras cujo gatilho/palavra já existe é ignorado. Ajustes e aparência **não** são
  tocados (a tela diz isso explicitamente).
* **Substituir** (`REPLACE`): dicionário, ajustes e comandos passam a ser os do arquivo; a tela
  pede confirmação antes.

Atomicidade: cada repositório é escrito de uma vez (`replaceAll` troca a lista inteira sob
lock e grava por arquivo temporário + rename; `settings.write` é uma única transação do
DataStore). A ordem é dicionário → ajustes → comandos, e uma exceção no meio dispara rollback
com o snapshot tirado antes de começar. Não existe transação entre os três repositórios (são
arquivos distintos): o pior caso é ficar com o dicionário novo e os comandos antigos, nunca
com um arquivo truncado.

### Política de versionamento

* `version` é obrigatório e incrementado **só** em mudança incompatível (campo removido,
  significado alterado, enum renomeado);
* adicionar campo **com default** não muda a versão: o leitor antigo ignora, o novo usa o
  default;
* versão nova detectada por leitor antigo → recusa com mensagem clara ("atualize o app");
* `MIN_SUPPORTED_VERSION` guarda o piso; hoje é 1.

## 4. O que foi verificado

Build e testes (máquina local):

* `:app:assembleDebug` → BUILD SUCCESSFUL; APK instalado no emulador API 35
  (`adb install -r`, package `com.expansor.keyboard.debug`).
* `:app:testDebugUnitTest` → BUILD SUCCESSFUL. `BackupCodecTest`:
  `tests="30" skipped="0" failures="0" errors="0"`.

Emulador (observado nas capturas, não inferido):

1. **Abre sem crash**: primeira execução com dados limpos (`pm clear`) cai no onboarding;
   `adb logcat` não registra `FATAL EXCEPTION` do processo do app.
2. **Onboarding**: "How to use", "Step 1 of 5", barra de progresso, texto do passo 1 e os
   botões *Skip* / *Next* renderizados. Depois de tocar em *Skip* e reabrir o app, ele vai
   direto para a Home — ou seja, `onboardingCompleted` ficou gravado no DataStore.
3. **Cartão de status**: com o IME habilitado e o Gboard em uso, mostrou
   *Installed on this device: Yes*, *Enabled in settings: Yes*, **Keyboard in use: No**
   (em vermelho) e *In use now: Gboard*. Depois que outro agente ativou o Expansor como
   teclado, o mesmo cartão passou a *Keyboard in use: Yes* e "All set: Expansor is your
   keyboard." — a leitura é do sistema, não um palpite.
4. **Tema**: o app estava claro e passou a escuro quando o modo escuro do sistema mudou,
   com a paleta de destaque recalculada (fundo `#131218`, `primaryContainer` violeta) —
   `ThemeMode.SYSTEM` seguindo o sistema de verdade. A tela de Ajustes em escuro também foi
   conferida.
5. **Lista de comandos**: campo de busca, contador "0 commands · 0 active", estado vazio com
   CTA e FAB "New command".
6. **Editor**: campos nome/gatilho/texto, ajuda "Type / on the keyboard to expand.", chips
   `{{nome}} {{data}} {{hora}} {{ano}}`, painel de prévia, switches de ativo/favorito/confirmar.
7. **Ajustes**: todas as seções (Appearance, Feedback, Typing, Language, Commands, Panels)
   com os controles refletindo o estado gravado (tema *System*, destaque *Violet* — o padrão
   atual do modelo, altura *Medium · 332 dp*).

Não foi possível concluir, porque o emulador estava sendo usado ao mesmo tempo por outro
agente (uma `AtividadeDeTesteDeDigitacao` do mesmo package ficava em primeiro plano e o auto mode do
harness bloqueou novas ações de direção do emulador): o fluxo "criar comando pela UI →
`files/commands.json`" e o teste de alternar um switch e reabrir o app não foram observados
por este agente. O caminho de dados equivalente é coberto pelos testes do codec e pelo
repositório (`RepositorioDeComandos.add`), mas a passada de ponta a ponta pela interface **não**
foi verificada aqui.

## 5. Limitações conhecidas

* Um app não pode escolher nem ativar um IME: só abrir as telas do sistema. Por isso o cartão
  de estado mostra "Ativar nas configurações" e "Escolher teclado" em vez de um botão mágico.
* A detecção de "teclado em uso" usa `InputMethodManager.getCurrentInputMethodInfo()`
  (API 34+) e cai para `Configuracoes.Secure.DEFAULT_INPUT_METHOD` nas versões anteriores. Em ROMs
  que escondem a lista de IMEs a leitura pode falhar; nesse caso o campo é `null` e a tela
  escreve "Não verificado" em vez de mentir.
* `Configuracoes.Secure.DEFAULT_INPUT_METHOD` reflete a última escolha do usuário; se ele trocar de
  teclado e voltar ao app sem reabrir o cartão, o valor é relido a cada `ON_RESUME`.
* O backup não inclui os emojis recentes nem o cache de aprendizado do teclado: são dados
  derivados, recriados com o uso, e ficam fora do arquivo de propósito.
* Não há transação única entre comandos, ajustes e dicionário (três arquivos); o rollback é
  melhor-esforço.

### Coordenação (importante para quem for integrar)

Enquanto este app foi escrito, **outro agente escreveu uma segunda UI de gerenciamento no
mesmo módulo**, no mesmo pacote `com.expansor.keyboard.ui`:

* `ui/AppNavigation.kt`, `ui/AtividadePrincipal.kt` (foi sobrescrito por este agente no fim),
  `ui/HomeScreen.kt`, `ui/CommandsScreen.kt`, `ui/SettingsScreen.kt`,
  `ui/DictionaryScreen.kt`, `ui/BackupScreen.kt`, `ui/OnboardingScreen.kt`,
  `ui/KeyboardAccess.kt`, `ui/BackupDocument.kt`, `ui/theme/ExpansorTheme.kt`;
* `res/values/strings_app.xml` e `res/values-en/strings_app.xml` com outro conjunto de chaves
  (`common_*`, `home_*`).

Para que o módulo compile com as duas convivendo, esta entrega usou nomes que não colidem:
as duas telas de mesmo nome ficam em pacotes diferentes (`ui.HomeScreen` vs
`ui.screens.HomeScreen`), as strings deste app foram para **`strings_ui.xml`** (`values/` e
`values-en/`, 232 chaves espelhadas) e o tema Material 3 deste app chama-se
**`ExpansorAppTheme`** (`ui/theme/Theme.kt`), porque `ExpansorTheme` já existia em
`ui/theme/ExpansorTheme.kt`. `AtividadePrincipal` é o ponto único: a versão atual é a deste agente
e é a que abre as telas de `ui/screens`. Quem for entregar o app deve apagar um dos dois
conjuntos — apagar o outro conjunto de telas, ou trocar o `AtividadePrincipal` para
`ExpansorAppShell` — e não deixar os dois.

Também apareceu no APK, vindo de outro agente, uma `AtividadeDeTesteDeDigitacao`
(`com.expansor.keyboard.debug/com.expansor.keyboard.debug.AtividadeDeTesteDeDigitacao`), que ocupa a tela
do emulador e atrapalhou a verificação; ela fica fora do escopo deste agente.
