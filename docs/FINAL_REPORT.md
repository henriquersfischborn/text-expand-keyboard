# Relatório final — Expansor (teclado Android com expansão de texto)

Data da entrega: 19/12/2026. Ambiente: JDK 17, Android SDK 35, Gradle 8.11.1, emulador API 35
(1080×2340, 420 dpi). **Nada foi instalado no computador do dono do projeto** e nada foi publicado:
sem repositório remoto, sem commit, sem serviço pago.

---

## 1. O que foi entregue

| Item | Onde |
|---|---|
| Teclado (IME nativo) | `app/src/main/java/com/expansor/keyboard/ime/**` |
| Motor de digitação, sugestão, autocorreção, comandos, armazenamento | `app/src/main/java/com/expansor/keyboard/core/**` |
| App administrativo (Compose/Material 3) | `app/src/main/java/com/expansor/keyboard/ui/**` |
| Léxico pt-BR/en + bigramas + catálogo de emojis (offline, 2,1 MB) | `app/src/main/assets/**` |
| Testes de JVM (236) | `app/src/test/**` |
| Testes de ponta a ponta no IME real (14) | `app/src/androidTest/**` |
| APK release (2,63 MiB) | `app/build/outputs/apk/release/app-release.apk` |
| APK debug (instalável para teste) | `app/build/outputs/apk/debug/app-debug.apk` |
| Documentação | `README.md` + `docs/**` (15 arquivos) |
| Relatórios das revisões independentes | `docs/review/**` |
| Auditoria técnica independente + adendo | `docs/AUDIT_REPORT.md` |

O teclado roda **sem nenhum serviço de acessibilidade**: é um `InputMethodService` com uma única
permissão (`VIBRATE`) e sem `INTERNET`.

---

## 2. Como foi executado (times de agentes, não simulados)

| Frente | O que produziu |
|---|---|
| Pesquisa (código aberto, plataforma Android, Google, design) | `docs/RESEARCH.md`, `docs/research/**` — inclui a conclusão honesta de que não existe API pública do Google para integração com Gboard, nem serviços pagos usados |
| Arquitetura | `docs/ARCHITECTURE.md`, esqueleto do container e das interfaces |
| Frontend do teclado | `VistaDoTeclado` (Canvas), grade calibrada pelas três capturas do teclado atual do dono, popup de acentos, painéis |
| Backend (motores) | léxico trie, sugestão, política de autocorreção, comandos, variáveis, backup |
| App administrativo | lista/edição de comandos, configurações, onboarding, importação/exportação |
| QA | `docs/review/QA_REVIEW.md` (gaps de teste e defeitos de comportamento) |
| Revisor de qualidade do teclado | `docs/review/QUALITY_REVIEW.md` (defeitos concretos de digitação/interação) |
| Verificador de independência de acessibilidade | `docs/review/ACCESSIBILITY_REVIEW.md` + `docs/ACCESSIBILITY_VALIDATION.md` |
| Privacidade, segurança e desempenho | `docs/review/PRIVACY_PERFORMANCE_REVIEW.md`, `docs/PERFORMANCE.md` |
| Auditor técnico independente | `docs/AUDIT_REPORT.md` |

Depois das revisões houve um ciclo de correção dirigido por elas; cada item corrigido está listado
em `docs/TEST_REPORT.md` §7 e no adendo de `docs/AUDIT_REPORT.md`, com o arquivo onde a correção
vive.

---

## 3. Código aberto estudado, e por que não foi usado

| Projeto | Licença | Decisão |
|---|---|---|
| HeliBoard | Apache-2.0 (derivado do AOSP) | Exige NDK 28 + `compileSdk 37`; o NDK é justamente o que contém dicionário, proximidade e bigramas. Sem ele o fork não sugere nada. |
| FlorisBoard | Apache-2.0 | Licença conveniente, mas **sem autocorreção implementada** (estava no roadmap): sobraria escrever o motor e aprender ~60 mil linhas alheias. |
| AnySoftKeyboard | Apache-2.0 | NDK 29 + AGP 9.4.1; mesma barreira, base mais antiga. |
| AOSP `LatinIME` | Apache-2.0 | Fonte de referência para formato de dicionário e política de correção; o formato binário `.dict` não foi portado (ver `docs/RESEARCH.md`). |

Nenhum APK, fonte ou asset do Gboard (ou de qualquer teclado instalado) foi copiado. Os assets de
palavras vêm de listas abertas e estão atribuídos em `docs/THIRD_PARTY_LICENSES.md`; as fontes são
as do sistema (`sans-serif`).

---

## 4. Como os subsistemas funcionam (resumo)

- **Digitação**: a palavra em edição vive na *região de composição* do editor (`setComposingText`),
  espelhada em `MotorDeDigitacao`. O commit acontece em espaço, pontuação, enter ou troca de tecla, e é
  aí — só aí — que a autocorreção decide. Tudo o mais (`deleteSurroundingText`, `KEYCODE_DPAD_*`)
  é revalidado imediatamente antes de tocar no texto.
- **Sugestões**: léxico em trie (45 884 palavras pt-BR, 46 000 en, bigramas), busca por distância
  com teto de nós, cache por palavra e portão bilíngue; `SpellCheckerSession` é suplemento
  opcional, consultado só quando o léxico local não conhece a palavra, com timeout e descarte de
  resposta atrasada.
- **Comandos**: `/gatilho` → texto longo, com `{{variáveis}}`, gatilhos validados, índice exato e
  por prefixo, expansão que só apaga texto depois de reconferir o token no cursor, e formulário de
  variáveis **dentro da janela do teclado** (nada vaza para o app de destino).
- **Teclado visual**: uma única `View` desenhada com Canvas (sem uma view por tecla), grade
  ponderada calibrada pelas capturas do teclado atual do dono, `ExploreByTouchHelper` publicando um
  nó por tecla e por item do popup de acentos.
- **Painéis** (emoji, comandos, transferência, ferramentas, variáveis): vivem na janela do IME. Os
  que precisam de texto (busca) mantêm as teclas na tela e recebem cada caractere por
  `DestinoDeTextoDoPainel`; o que não é consumido é descartado, nunca vai para o app.
- **Dados**: comandos e dicionário pessoal em JSON atômico (temporário único + `ATOMIC_MOVE`,
  revisão monotônica, monitor por arquivo); configurações em DataStore; leitura inicial fora da
  thread principal.

---

## 5. Testes: o que rodou, o que passou, o que não rodou

| Tipo | Quantidade | Resultado |
|---|---|---|
| JVM (`:app:testDebugUnitTest`) | **236 testes / 18 classes** | **236 passam, 0 falham** |
| Ponta a ponta no IME real (emulador API 35, `am instrument`) | **14 testes** | **OK (14 tests)**, ~105 s |
| Compilação | `assembleDebug`, `assembleRelease`, `assembleDebugAndroidTest` | sucesso |

**Não rodou / não é coberto por teste automatizado** (está no roteiro manual):

- TalkBack real (a árvore de nós é verificada por `UiAutomation`, a experiência com leitor não).
- Vibração e som do teclado.
- Seletor de arquivos (SAF) do backup — só o codec tem 30 testes.
- Gestos: toque longo sem arrastar, arrastar o cursor na barra de espaço, repetição do backspace.
- Paisagem no aparelho.
- **Nada foi executado no Moto G47.**

---

## 6. Auditoria independente

`docs/AUDIT_REPORT.md` (auditor separado, leitura estática, sem executar código) emitiu
**APROVADO COM RESTRIÇÕES**, com 0 BLOCKER e 4 HIGH abertos naquele momento. Os 4 HIGH e 7 dos 9
MEDIUM/LOW foram corrigidos em seguida; o adendo ao fim do mesmo arquivo registra, achado por
achado, o que foi feito, o que ficou aberto (código sem chamador; anúncio do valor no formulário de
variáveis) e onde o coordenador discordou do revisor (a precedência de "Ativação automática" sobre
"confirmar antes de expandir").

---

## 7. Limitações honestas

1. **Sem integração com o Google.** Não existe API pública para "usar o dicionário/corretor do
   Gboard" nem para ler o histórico de digitação dele. O que existe, e é usado, é
   `TextServicesManager`/`SpellCheckerSession` — um corretor do sistema que pode ser um app de
   terceiros com acesso à rede; por isso ele é opcional, desligável e **não** é consultado em
   campos sensíveis nem sob `IME_FLAG_NO_PERSONALIZED_LEARNING`.
2. **Comportamento depende do app hospedeiro** em três pontos: `deleteSurroundingText` durante
   composição (WebView ignora em algumas versões — o motor chama `finishComposingText` antes),
   `KEYCODE_DPAD_*` para mover o cursor e `performEditorAction`. Nada disso é garantido por
   contrato público.
3. **TalkBack** foi validado pela árvore de acessibilidade, não pelo leitor em uso.
4. **Números de desempenho** foram medidos em JVM e no emulador; não são números de ARM.
5. A janela do IME cresce 220 dp quando um painel de busca abre; em paisagem a altura do painel é
   reduzida por cálculo (piso de 120 dp), mas esse caso não foi medido em aparelho.

---

## 8. O que precisa ser validado no Moto G47

Roteiro completo em `docs/TEST_REPORT.md` §6. Em resumo:

1. Habilitar o teclado **sem** serviço de acessibilidade e confirmar que ele aparece e digita.
2. `bom dia`, `nao`, `voce`, `informacao` e conferir as correções.
3. Campo de senha: nada corrigido, sugerido, aprendido — e o painel de comandos não abre.
4. `/bomdia` em um app de terceiros; comando com `{{nome}}` preenchendo o formulário inline.
5. Gestos: backspace contínuo, arrastar na barra de espaço, toque longo no espaço (idioma) e em
   `a`/`e`/`o` (acentos); abrir a busca de emoji e digitar nela.
6. TalkBack: navegação, anúncio dos chips de comando/desfazer, popup de acentos pelo toque longo.
7. Medir memória e abertura (`dumpsys meminfo`, `am start -W`) e comparar com `docs/PERFORMANCE.md`.
8. Exportar backup, desinstalar, reinstalar e importar.

---

## 9. Como compilar e instalar

```bash
# build (não instala nada no sistema)
./gradlew :app:assembleDebug            # APK de teste
./gradlew :app:assembleRelease          # APK final (2,63 MiB)
./gradlew :app:testDebugUnitTest        # 236 testes de JVM

# no aparelho, com depuração USB habilitada
adb install -r app/build/outputs/apk/release/app-release.apk
# o APK release é assinado com a chave de depuração deste projeto; para distribuir, assine com a sua
adb shell ime enable  <pacote>/com.expansor.keyboard.ime.TecladoExpansor
adb shell ime set     <pacote>/com.expansor.keyboard.ime.TecladoExpansor
```

No APK debug o pacote é `com.expansor.keyboard.debug`; no release, `com.expansor.keyboard`. O
teclado também pode ser escolhido em Configurações → Sistema → Idiomas → Teclados → Gerenciar
teclados.
