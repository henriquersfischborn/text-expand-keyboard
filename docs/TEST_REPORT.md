# Relatório de testes — Expansor

Data: 2026 (build final). Ambiente: JDK 17 Temurin, Android SDK 35, emulador API 35
(x86_64, 1080×2340, 420 dpi). Nenhum teste foi rodado no Moto G47 — o roteiro está no fim.

---

## 1. Resultado em uma tabela

| Suíte | Onde roda | Quantidade | Resultado |
|---|---|---|---|
| Testes unitários (JVM) | `app/src/test` | **236 testes / 18 classes** | **236 passam, 0 falham** |
| Testes de ponta a ponta (IME real) | `app/src/androidTest` | **14 testes** | **14 passam, 0 falham** |
| Teste de documento (diagnóstico de acessibilidade) | `app/src/androidTest` | 1 (`TesteDeAcessibilidade`) | roda e imprime a árvore de acessibilidade; não faz asserções |
| Validação em aparelho físico (Moto G47) | manual | roteiro em §6 | **não executada** (sem acesso ao aparelho) |

Comandos exatos:

```bash
# unitários
./gradlew :app:testDebugUnitTest

# ponta a ponta (teclado instalado no emulador/aparelho)
./gradlew :app:assembleDebug :app:assembleDebugAndroidTest
adb install -r app/build/outputs/apk/debug/app-debug.apk
adb install -r app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
adb shell am instrument -w -e class com.expansor.keyboard.e2e.TesteDePontaAPontaDoTeclado \
  com.expansor.keyboard.debug.test/androidx.test.runner.AndroidJUnitRunner
```

---

## 2. Testes unitários (JVM, 236)

| Classe | Testes | O que protege |
|---|---|---|
| `backup.TesteDoCodificadorDeBackup` | 30 | formato do backup, versão, validação de import, rejeição de arquivo corrompido |
| `core.typing.TesteDoMotorDeDigitacao` | 39 | máquina de estados da digitação: composição, commit, autocorreção no commit, desfazer, comandos, espaços, pontuação |
| `lang.TesteDoLexicoDeDicionario` | 26 | trie, busca por distância, frequência, bigramas |
| `suggest.TesteDoProvedorDeSugestoesDoMotor` | 25 | chips, palavra digitada primeiro, capitalização espelhada, bilíngue |
| `suggest.TesteDoMotorDeAutocorrecaoPorPolitica` | 21 | os nove portões da política, margens, abreviações |
| `emoji.TesteDoRepositorioDeEmoji` | 19 | catálogo, busca sem acento, recentes, tom de pele |
| `lang.TesteDoCarregadorDeLexico` | 13 | leitura dos assets, tolerância a linha corrompida |
| `core.expansion.TesteDoInterpretadorDeVariaveis` | 12 | `{{variável}}`, valores padrão, variáveis embutidas |
| `suggest.TesteDoProvedorDeCorretorDoSistema` | 8 | um callback por consulta, timeout, cancelamento por geração |
| `keyboard.TesteDeGeometriaDoTeclado` | 9 | pesos e frações da grade (as teclas preenchem a largura sem sobra) |
| `core.expansion.TesteDoValidadorDeGatilhos` | 8 | gatilhos válidos, duplicata, normalização |
| `lang.TesteDoProvedorDeLexico` | 7 | carga por idioma e estado "pronto" |
| `lang.TesteDoDetectorDeIdioma` | 7 | portão bilíngue |
| `core.expansion.TesteDoDetectorDeTokenDeComando` | 6 | limites do token: URL, e-mail, `and/or` não são comandos |
| `core.expansion.TesteDoIndiceDeComandos` | 3 | índice exato e por prefixo |
| `suggest.TesteDePoliticaComAssetsReais` | 1 | **política contra os assets reais** (não fixtures): `nao→não`, `voce→você`, e palavras reais intactas (`e`, `é`, `está`, `pôde`) |
| `lang.TesteDeFumacaDosAssetsReais` | 1 | assets reais respondem `voce→você`, `teh→the`, bigramas não vazios |
| `lang.TesteDeDesempenhoDoLexico` | 1 | números de carga e latência (ver `PERFORMANCE.md`) |

---

## 3. Testes de ponta a ponta (IME real, UiAutomator, 14)

Todos dirigem o teclado como um usuário: encontram a tecla pelo **nó de acessibilidade** que o
`ExploreByTouchHelper` publica (descrições vêm dos recursos do app, então funcionam em pt-BR e
em inglês) e depois leem o `EditText` real de uma Activity de teste (`AtividadeDeTesteDeDigitacao`, só no
build de debug).

| Teste | Verifica |
|---|---|
| `digitaLetrasNoAppDeDestino` | digitar `bom` resulta em `Bom` (capitalização automática real) |
| `apagarRemoveUmCaractere` | ⌫ apaga exatamente um caractere |
| `espacoConfirmaAPalavraEAcrescentaUmEspaco` | espaço confirma a palavra e insere o espaço |
| `shiftProduzMaiuscula` | shift produz maiúscula e volta ao normal |
| `paginaDeSimbolosDigitaArroba` | troca para a página de símbolos e digita `@` |
| `toqueLongoExpoeAsOpcoesDeAcento` | toque longo publica as opções de acento (`ã`) como nós de acessibilidade |
| `autocorrecaoDevolveOsAcentos` | `nao` + espaço vira `Não` (autocorreção real com o léxico real) |
| `campoDeSenhaNaoSugereNemCorrige` | em campo de senha, `nao` fica `nao ` — sem correção, sem capitalização |
| `campoNumericoComecaNoLayoutNumerico` | campo numérico abre no teclado numérico |
| `painelDeEmojiInsereUmEmoji` | o painel de emojis abre, publica células acessíveis e insere um emoji (par surrogado) no campo |
| `comandoDigitadoExpandeDepoisDaConfirmacao` | `/bomdia` + confirmação substitui o token pelo texto |
| `cancelarUmComandoMantemOTextoDigitado` | recusar o comando preserva o texto digitado |
| `comandoComVariaveisAsPedeAntesDeInserir` | `/ola` com `{{nome}}` abre o formulário **dentro do teclado**, não substitui o token antes da confirmação, e insere `Olá, ana!` ao confirmar |

Os testes são determinísticos por construção: cada um **restaura as configurações padrão** e
esvazia a lista de comandos no `setUp`, verificam o IME ativo em `Settings.Secure` antes de
digitar, esperam a janela do IME **e** o `InputConnection` ficarem prontos, e reenviam uma tecla
quando a injeção sintética é engolida por um relayout.

---

## 4. Defeitos reais encontrados por estes testes (e corrigidos)

Esta seção existe porque é o valor do teste: cada linha foi um bug de verdade, encontrado na
validação de ponta a ponta, não em revisão de estilo.

| # | Sintoma | Causa raiz | Correção |
|---|---|---|---|
| 1 | O sistema voltava para o Gboard logo após instalar | `lateinit vistaDoTeclado` acessado em `onStartInput`, que o framework pode entregar **antes** de `onCreateInputView` → o processo do IME morria | `aplicarLayoutDoCampo()` protegido por `::vistaDoTeclado.isInitialized`, chamado nos dois callbacks |
| 2 | Digitar `bom` produzia `om` — a primeira letra sumia | Na primeira edição do campo o cursor é desconhecido (`-1`); o framework então reporta a seleção e o motor interpretava isso como "o usuário moveu o cursor", descartando a palavra em composição — a tecla seguinte **substituía** a primeira letra | `MotorDeDigitacao.onUpdateSelection` passa a adotar a seleção reportada em vez de descartar a palavra (+ teste de regressão) |
| 3 | O chip de sugestão/undo/comando não reagia a toque | `PastilhaDeTexto.limpar()` chamava `setOnClickListener(null)`; depois do primeiro `render()` nenhum chip tinha listener, e como continuavam `clickable` engoliam o toque | `limpar()` só desabilita o clique; o listener é instalado uma vez no `init` |
| 4 | A fileira de baixo do teclado acionava o gesto de voltar do sistema | A janela do IME se estende atrás da barra de navegação e o layout não reservava esse espaço | `paddingBottom` = inset de `navigationBars`/`mandatorySystemGestures` no root do IME |
| 5 | `nao` nunca virava `não` no aparelho (só nos testes) | Dois problemas de dados: (a) o léxico continha a própria grafia errada `nao`; (b) o léxico inglês contém `nao` como ruído de corpus e o portão bilíngue protegia a palavra | `tools/fix-lexicon-folds.ps1` remove grafias sem acento que o dicionário AOSP não reconhece; a etapa de acentos da política roda antes do portão bilíngue |
| 6 | `é`, `à` estavam ausentes do léxico | `build-lexicon.ps1` está em UTF-8 **sem BOM**; o Windows PowerShell 5.1 lê o arquivo como ANSI, então os literais acentuados das listas de letras válidas viravam mojibake | arquivo salvo com BOM; o build agora mantém `é` (8,6 M de ocorrências) e `à` |
| 7 | Chip de comando invisível com a faixa de sugestões desligada | `renderizarFaixa` escondia a faixa sempre que `mostrarFaixaDeSugestoes = false`, mas a confirmação de comando depende dela | a faixa aparece quando há comando pendente ou correção para desfazer, mesmo com sugestões desligadas |

---

## 5. O que **não** foi testado automaticamente

Para não dar impressão falsa de cobertura:

* **Painel de comandos, painel de área de transferência e painel de ferramentas** foram
  verificados à mão no emulador (abrem, desenham, inserem), mas não têm teste automatizado. O
  painel de emojis passou a ter (`painelDeEmojiInsereUmEmoji`).
* **Backup/restauração por SAF** tem 30 testes de codec (formato, validação, corrupção), mas o
  seletor de arquivos do sistema não é exercitado por teste.
* **Vibração e som** não são verificáveis em teste automatizado.
* **Repetição do backspace por toque contínuo**, **arrastar o cursor na barra de espaço** e
  **troca de idioma por toque longo no espaço** são gestos sem teste automatizado.
* Nada foi validado em aparelho Motorola.

---

## 6. Roteiro de validação no Moto G47 (a fazer)

1. Instalar o APK e **habilitar o teclado** (Configurações → Sistema → Idiomas → Teclados →
   Gerenciar teclados → Expansor). Confirmar que ele aparece **sem** pedir serviço de
   acessibilidade.
2. Selecionar o Expansor no campo de texto (ou pela barra de espaço).
3. Digitar `bom dia`, `nao`, `voce`, `informacao` e confirmar as correções.
4. Em um campo de senha, digitar `nao` e confirmar que **nada** é corrigido, sugerido ou aprendido.
5. Criar o comando `/bomdia` no app, digitá-lo em um app de terceiros (WhatsApp/Messages) e
   confirmar a expansão pelo chip.
6. Criar um comando com `{{nome}}` e confirmar que o formulário abre **dentro do teclado** e que
   o texto digitado nele **não** vaza para o app de destino.
7. Testar os gestos: backspace contínuo, arrastar na barra de espaço para mover o cursor, toque
   longo no espaço para trocar o idioma, toque longo em `a`/`e`/`o` para acentos.
8. Ativar o TalkBack e navegar pelo teclado: cada tecla deve ser anunciada; o toque longo em uma
   tecla com acentos deve **abrir** o popup de variantes (não inserir direto), e o toque longo na
   barra de espaço deve trocar o idioma.
9. Medir: `adb shell dumpsys meminfo com.expansor.keyboard` e `adb shell am start -W -n
   com.expansor.keyboard/.ui.AtividadePrincipal` (comparar com `PERFORMANCE.md`).
10. Exportar um backup, desinstalar, reinstalar e importar.

---

## 7. Rodada de revisão: o que foi encontrado, corrigido e coberto por teste

Antes da entrega, quatro revisões independentes leram o código (acessibilidade, QA, qualidade e
privacidade/desempenho) e escreveram seus relatórios em `docs/review/`. A lista completa, com o
que ficou aberto, está em `docs/AUDIT_REPORT.md`. O que virou teste:

| Defeito (revisão) | Correção | Teste que protege |
|---|---|---|
| busca do painel de emoji/comando impossível (BLOCKER) | `TecladoExpansor.aplicarLayoutDoPainel` mantém as teclas visíveis abaixo do painel; toda tecla passa por `DestinoDeTextoDoPainel` e o que não é consumido é descartado | `buscaDeEmojiEAEditavelENuncaVazaParaOApp` (ponta a ponta) |
| dois espaços depois de pontuação (BLOCKER) | `MotorDeDigitacao.espacoPressionado` não empilha espaço | `espaco depois de uma pontuacao que ja espacou nao acrescenta um segundo espaco` |
| espaço automático no meio de e-mail/URL/decimal (BLOCKER) | `RegrasDeTexto.pontuacaoContinuaSintaxe` + `PerfilDoCampo.ehEmail/ehUri/numerico` | `a pontuacao inteligente nunca separa um email digitado em um campo de email`, `um numero decimal mantem o seu ponto` |
| ativação automática de comando nunca expandia (BLOCKER) | `MotorDeDigitacao.expandirComandoAutomaticamente`, chamado de espaço, pontuação e enter | `a ativacao automatica expande um comando quando o espaco e pressionado` |
| chip de favorito inseria lixo durante um token (HIGH) | o chip substitui o token quando há um token no cursor | `a pastilha de comando favorito substitui o token sendo digitado` |
| shift não redesenhava as teclas (HIGH) | `VistaDoTeclado.definirShift` reconstrói o layout quando a caixa muda | verificado no aparelho: as descrições passam a "Key A" (o teste de ponta a ponta encontra a tecla nas duas caixas) |
| backspace contínuo apagava um caractere a mais ao soltar (HIGH) | `EstadoDoPonteiro.repeticaoIniciada` + limite `MAXIMO_DE_REPETICOES` | gesto sem teste automatizado (ver §5) |
| desfazer não funcionava quando a correção veio na pontuação (MEDIUM) | `MotorDeDigitacao.desfazerUltimaCorrecao` aceita separadores depois da palavra | `desfazer uma correcao feita na pontuacao restaura a palavra digitada` |
| mover o cursor com palavra em composição (HIGH) | `moverCursor` chama `finishComposingText()` | `mover o cursor encerra a regiao de composicao` |
| gatilho com acento tratado como comando (LOW) | `DetectorDeTokenDeComando.ehCaractereDeGatilho` aceita só `a-z 0-9 _ -` | `um token acentuado nunca e tratado como comando` |
| acentos além do primeiro inalcançáveis por leitor de tela (HIGH) | `ACTION_LONG_CLICK` abre o popup; itens publicados como nós | `toqueLongoExpoeAsOpcoesDeAcento` (lê a árvore pelo `UiAutomation`, com o dedo pressionado) |
| troca de idioma inacessível por leitor de tela (HIGH) | `ACTION_LONG_CLICK` na barra de espaço | verificado por código; falta TalkBack real (§6, passo 8) |
| escrita não atômica / gravações fora de ordem (BLOCKER de privacidade) | `ArquivosAtomicos` (temporário único + `ATOMIC_MOVE`, sem apagar o alvo) e revisão monotônica nos repositórios | revisão estática; os 30 testes de `TesteDoCodificadorDeBackup` cobrem o formato, não a atomicidade |
| três leituras de disco na thread principal ao iniciar (BLOCKER) | carregamento assíncrono em `RepositorioDeConfiguracoes`, `RepositorioDeComandos` e `RepositorioDeDicionarioPessoal` | revisão estática |
| área de transferência lida a cada exibição do teclado (HIGH) | leitura só em `VistaDoPainelDeCopias.aoAbrir` | revisão estática |
| sugestão do corretor do sistema podia cair num campo de senha (HIGH) | `identificadorDaSessaoDoCampo` + `PerfilDoCampo.corretorDoSistemaPermitido` | revisão estática |
| comando em caixa mista nunca expandia (HIGH, auditoria) | `MotorDeDigitacao.expandirComandoNoCursor` usado pelo chip, pela expansão automática e pelo formulário | `um comando digitado em caixa mista ainda expande` |
| campo de e-mail recebia sugestão e autocorreção (HIGH, auditoria) | `PerfilDoCampo.sugestoesPermitidas/expansoesPermitidas` excluem `ehEmail` | `um campo de email nunca autocorrige o endereco sendo digitado` |
| painel de comandos abria em campo de senha pela barra de ferramentas (HIGH, auditoria) | `PainelDoTeclado.expoeDadosDoUsuario` + guarda única em `alternarPainel`; botão escondido no campo sensível | revisão estática |
| painel de busca de 220 dp não cabia em paisagem (HIGH, auditoria) | `TecladoExpansor.alturaDoPainelDeDigitacaoDp` limita a altura pelo espaço disponível na tela | revisão estática |
| corretor do sistema morria após o primeiro `onDestroy` (MEDIUM, auditoria) | o `SuporteAoCorretorDoSistema` é de processo e não é mais fechado no `onDestroy` | revisão estática |
| segundo espaço descartado com "ponto por espaço duplo" desligado (MEDIUM, auditoria) | só o espaço inserido pela pontuação inteligente é consumido (`ultimoEspacoFoiAutomatico`) | revisão estática |
| revisão de gravação checada fora do lock (MEDIUM, auditoria) | `ArquivosAtomicos.gravarTexto` recebe a condição e a avalia dentro do lock | revisão estática |
| "Emojis" e "quantos recentes" eram configurações inertes (MEDIUM, QA) | `teclaDeEmojiAtiva` no layout + `limiteDeEmojisRecentes` aplicado; guarda em `alternarPainelDeEmoji` | `desligar o emoji remove a tecla e entrega a largura dela a barra de espaco` |
| formulário de variáveis atrás de um painel, teclas indo para a busca (MEDIUM, auditoria) | `fecharPainel()` antes do formulário e prioridade do formulário em `obterDestinoDeTexto` | revisão estática |
| reaplicar tema reabria o painel e apagava a busca (MEDIUM, auditoria) | `VistaDePainelSimples.atualizarCores()` em vez de `aoAbrir()` | revisão estática |

Números finais da rodada: **236 testes de JVM (18 classes), 0 falhas** e
**14 testes de ponta a ponta no emulador (API 35), 0 falhas**.
