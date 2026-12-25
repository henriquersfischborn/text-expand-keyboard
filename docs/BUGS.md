# Registro de bugs

`ESTADO: VIVO — mantenha atualizado.` Este é o registro **único** de defeitos do projeto: o que está
aberto e o que já foi corrigido. A cada tarefa que encontra ou corrige um bug, acrescente ou altere
uma linha aqui, na mesma alteração.

Os documentos `docs/TEST_REPORT.md`, `docs/AUDIT_REPORT.md`, `docs/PROGRESS.md` e `docs/review/**`
são **históricos**: guardam o relato de como o defeito foi descoberto, com detalhe e números da
época. Não os edite; a verdade viva está nesta tabela.

Severidade: **BLOCKER** (impede o uso) · **ALTA** (quebra promessa do produto) · **MÉDIA**
(degrada) · **BAIXA** (dívida/incômodo).

---

## 1. Abertos

| ID | Sev. | Sintoma | Situação | Origem |
|---|---|---|---|---|
| BUG-001 | BAIXA | Código morto: `MotorDeDigitacao.manterPalavraDigitada`, `sugestoesDeComandoParaOTrechoAtual`, `expandirComandoPorIdentificador` não são chamados em produção | Mantido de propósito: são pontos de extensão documentados. `apagarPalavra` saiu desta lista — virou produção na fase de palavra do apagar segurado (Issue #5) | `docs/AUDIT_REPORT.md` L-2 |
| BUG-002 | ALTA | Nunca validado em aparelho físico (Moto G47); só emulador API 35 | **O Moto G47 está plugado por ADB desde 24/12/2026** (Android 16, 1080x2400, 390 dpi). Vibração, som, TalkBack real e desempenho continuam sem medição: aparelho conectado não é aparelho validado. Quem valida é o dono | `docs/TEST_REPORT.md` §6 |
| BUG-003 | MÉDIA | Sem teste automatizado: painéis de comandos/transferência/ferramentas, seletor SAF de backup, vibração/som, arrastar cursor, troca de idioma por toque longo | Cobertura parcialmente ampliada: toque rápido em sequência, recuo lateral, dedo que sai e volta, espaço com deriva mínima agora têm teste. **A repetição do backspace passou a ter teste em 24/12/2026** — de JVM (`TesteDaCadenciaDeApagamento`, a regra) e de ponta a ponta (`segurarOApagarTrocaParaPalavraPorPalavra`, o gesto no IME real), Issue #5. Arrastar cursor e troca de idioma por toque longo continuam sem teste | `docs/TEST_REPORT.md` §5 |
| BUG-004 | BAIXA | `ui/BuscaDeTexto` duplica `core/text/BuscaDeTexto` com assinaturas diferentes (`corresponde(texto, consulta)` × `corresponde(agulha, vararg textos)`) | Risco de import trocado; consolidar num só e apagar o outro | Refatoração de nomenclatura (24/12/2026) |
| BUG-005 | BAIXA | Constantes de enum da camada visual ainda em inglês (`TeclaEspecial.SHIFT`, `EstiloDaTecla.CHARACTER`, `IconeDeTecla.ENTER`, `ModoDoTeclado.ALPHA`) | Inconsistente com o resto do código em português; renomear exige tocar `ime/keyboard/**` + `TesteDeGeometriaDoTeclado` | Refatoração de nomenclatura (24/12/2026) |
| BUG-006 | BAIXA | `docs/ARCHITECTURE.md` §2 prometia domínio "apenas Kotlin/JVM", mas `PerfilDoEditor` importa `InputType`/`EditorInfo` e `MotorDeDigitacao` importa `KeyEvent`; e chamava de "domínio" pacotes que usam `Context` | Regra real descrita em `AGENTS.md` §3; `ARCHITECTURE.md` §2 a corrigir na próxima tarefa | Auditoria da documentação (24/12/2026) |
| BUG-007 | MÉDIA | `docs/TEST_REPORT.md` e `docs/FINAL_REPORT.md` falam em 14 testes instrumentados; a suíte tem **30** (todos passando). A contagem viva está aqui e no `tools/verificar.ps1` | Execução no emulador (24/12/2026) |
| BUG-008 | ALTA | Digitação rápida **perde letras já escritas** e, com elas, o corretor: `MotorDeDigitacao.selecaoAlterada` tratava qualquer divergência entre a posição que o editor informa e a previsão local como "o usuário moveu o cursor", chamava `limparComposicao()` **sem** `encerrarComposicao()` e a tecla seguinte enviava `setComposingText` do buffer inteiro por cima de uma região de composição que o editor ainda considerava viva: as letras anteriores eram substituídas. Com o buffer zerado, o pedido de sugestão ia como "palavra vazia" — a faixa mostrava a previsão da próxima palavra, ou nada, enquanto o usuário digitava | **Corrigido no código — aguardando validação do dono.** Ver a análise do mecanismo logo abaixo; testes `um informe de selecao atrasado nao engole a palavra em composicao`, `depois de um eco a faixa continua sendo da palavra sendo digitada`, `um movimento real de cursor encerra a regiao de composicao` e `um editor que confirma a composicao sozinho nao duplica a palavra` | Diagnóstico do caminho de texto (24/12/2026) — Issue #4 |
| BUG-053 | MÉDIA | `tools/verificar.ps1` acusava classe inexistente para strings que nunca foram classe: procurava o pacote do app em **todo** o dump do manifesto, então o `package` (`...keyboard.debug`), a autoridade do provedor do `androidx.startup` (`...debug.androidx-startup`) e o nome da permissão `...DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION` viravam "classe citada e não encontrada". O passo 5 de §7 reprovava qualquer tarefa mesmo com o APK correto | **Corrigido no código — aguardando validação do dono.** O passo agora só olha `android:name` de elementos que carregam classe (`application`, `activity`, `activity-alias`, `service`, `receiver`, `provider`, `instrumentation`). Continua pegando o erro para o qual existe: alimentado com um dump em que a atividade aparece como `TypeTestActivity`, reprova; e imprime os 4 nomes reais do APK | Verificação da tarefa do Issue #2 (24/12/2026) |
| BUG-054 | ALTA | *"O caps lock de uma letra só não funciona: ele faz como se fosse caps lock ativado"* — o shift de **um** caractere travava as maiúsculas | **Corrigido no código — aguardando validação do dono.** Ver a análise do mecanismo logo abaixo; testes em `TesteDoMotorDeDigitacao`, `TesteDeGeometriaDoTeclado` e `TesteDePontaAPontaDoTeclado` | Relato do dono no aparelho dele (v1.0.2, 24/12/2026) |
| BUG-055 | ALTA | *"O slider de emojis não vai para cima"*: a grade sobe com o dedo e **volta para o topo** ao soltar, então nunca se chega aos emojis do fim da categoria. Mecanismo: `GradeDeEmoji.arremessar` passava ao `OverScroller` a velocidade **do dedo** sem inverter o sinal — dedo subindo é velocidade negativa, e o arremesso corria para a posição 0, desfazendo a rolagem que o dedo tinha acabado de fazer | **Corrigido no código — aguardando validação do dono.** `fling(0, scrollY, 0, -velocityY, …)`; teste `aGradeDeEmojiRolaComOArrastoParaCima` (arrasta de verdade e exige que o topo da grade saia da primeira fileira) | Relato do dono no aparelho dele (24/12/2026) |
| BUG-056 | ALTA | *"Quando eu selecionar os emojis, o teclado de letras deve sumir para eu visualizar só os emojis"*: o seletor abria com as teclas de letras na parte de baixo, o que limitava a grade a três fileiras (220 dp de painel) | **Corrigido no código — aguardando validação do dono.** O seletor toma a coluna inteira (`PainelDoTeclado.ocupaAColunaInteira`, `DestinoDeTextoDoPainel.usaAsTeclas`), barra e faixa inclusive; tocar na busca traz as teclas de volta. Testes `painelDeEmojiEscondeAsTeclasDeLetra` e `buscaDeEmojiEAEditavelENuncaVazaParaOApp` | Relato do dono no aparelho dele (24/12/2026) |
| BUG-057 | MÉDIA | *"Quando eu vou para caracteres especiais, o texto 1234 atravessa o botão"*: o rótulo da tecla do teclado numérico é desenhado numa tecla de uma coluna só (~30 dp), larga demais para quatro dígitos — o texto passava por cima da tecla vizinha | **Corrigido no código — aguardando validação do dono.** Rótulo em duas linhas (`12` sobre `34`), com `VistaDoTeclado` desenhando uma linha por linha. Teste `a tecla do teclado numerico desenha 12 sobre 34 em duas linhas` | Relato do dono no aparelho dele (24/12/2026) |
| BUG-058 | BAIXA | *"A aba de sugestão está pequena"*: a faixa de sugestões tinha 30 dp — as pastilhas encostavam nas bordas da banda | **Corrigido no código — aguardando validação do dono.** Faixa com 40 dp e presets de `AlturaDoTeclado` +10 dp cada, de modo que a área das teclas (224 dp no compacto) não encolhesse; `TesteDeGeometriaDoTeclado` trava os dois números | Relato do dono no aparelho dele (24/12/2026) |
| BUG-059 | BAIXA | Suíte instrumentada falha de forma intermitente com *"o teclado Expansor nunca ficou pronto"* (`aguardarJanelaDoIme`, 8 s de espera por janela de IME **e** editor vinculado). Em duas execuções seguidas a vítima foi um teste diferente (`toqueQueSaiEDevolveParaATeclaAindaDigita`, `shiftProduzMaiuscula`), e cada um passa isolado — é espera curta demais num emulador sob pressão de memória (a máquina estava com ~1,8 GB livres e o sistema teve ANRs) | **Aberto.** Corrigir é aumentar/refinar a espera do próprio teste; não é defeito do teclado | Verificação de 24/12/2026 (v1.0.5) |
| BUG-060 | ALTA | *"Quando tem uma palavra selecionada ele não remove o texto selecionado"*, somado a *"ele fica removendo letra que não devia"*: o `⌫` não apagava a seleção e ainda comia o caractere de trás dela | **Corrigido no código — aguardando validação do dono.** Ver a análise do mecanismo logo abaixo; testes `apagar com texto selecionado remove a selecao e nada antes dela` (JVM) e `apagarComTextoSelecionadoRemoveSoASelecao` (IME real) | Relato do dono no aparelho dele (v1.0.5, 24/12/2026) |
| BUG-061 | MÉDIA | *"Ele fica removendo letra que não devia"*, segunda causa: quando o editor apaga por pontos de código **e devolve `false`** (WebView entre eles), o motor acreditava no booleano e repetia o apagamento pela via de unidades UTF-16 — duas letras por toque | **Corrigido no código — aguardando validação do dono.** `apagarPontosDeCodigoAntes` confere no campo se o texto mudou antes de tentar de novo (compara com o contexto em cache, sem leitura extra na via normal); teste `um editor que apaga e responde que nao apagou nao leva duas letras` | Relato do dono no aparelho dele (v1.0.5, 24/12/2026) |
| BUG-062 | ALTA | *"O botão de backspace às vezes não clica com o toque"*: **(a)** a repetição do apagar segurado era cancelada quando o dedo escorregava para fora da tecla e nunca era reagendada, então segurar com tremor apagava uma letra e parava; **(b)** o toque era decidido pelo **último `MOVE`**, e um dedo que voltasse para a tecla sem gerar outro `MOVE` tinha a tecla descartada no levantar | **Corrigido no código — aguardando validação do dono.** A repetição é reagendada na volta (`agendarRepeticaoDeApagamento`) e a decisão passou a ser do ponto de **soltura** (`pontoPertenceATecla`, implementação única compartilhada com o deslize que cancela); teste `segurarOApagarContinuaDepoisDeODedoEscorregarParaFora` (IME real) | Relato do dono no aparelho dele (v1.0.5, 24/12/2026) |
| BUG-063 | ALTA | *"Quando o corretor corrige uma palavra e eu dou backspace pra voltar na palavra, ele descorrige; não é pra fazer isso, corrigiu corrigiu"*: o **primeiro** `⌫` depois de uma autocorreção desfazia a correção (`não` voltava a ser `nao`) em vez de apagar | **Corrigido no código — aguardando validação do dono.** Mudança de política pedida pelo dono, não regressão: `apagarPressionado` deixou de consultar `ultimaCorrecao` e passou a esquecê-la (o desfazer continua existindo como ação explícita). Testes `apagar depois de uma autocorrecao apaga um caractere e nao desfaz a correcao` (JVM) e `apagarDepoisDaAutocorrecaoNaoDesfazACorrecao` (IME real) | Relato do dono no aparelho dele (v1.0.6, 24/12/2026) |
| BUG-064 | ALTA | *"Às vezes eu clico numa tecla e ele digita outra"*: tocar — ou apenas segurar meio segundo — uma letra com acento digitava uma variante acentuada (`a` saía `ã`, `c` saía `ć`) | **Corrigido no código — aguardando validação do dono.** Ver a análise do mecanismo logo abaixo; teste `tocarESegurarLevementeNumaLetraComAcentoNaoDigitaOutraLetra` (IME real, digita `À` no código antigo) | Relato do dono no aparelho dele (v1.0.6, 24/12/2026) |

| BUG-065 | ALTA | *"Às vezes em alguns campos de texto o teclado não abre; eu clico e ele simplesmente não abre. Aí eu tenho que fechar o aplicativo e abrir de novo"*: o processo do teclado morria com `IllegalStateException: The specified child already has a parent` em `InputMethodService.setInputView`, **a cada mudança de configuração** (girar o aparelho, tamanho da fonte, modo escuro). Depois do crash a sessão do método de entrada no aplicativo de destino ficava quebrada, e o teclado só voltava reabrindo o aplicativo | **Corrigido no código — aguardando validação do dono.** Ver a análise do mecanismo logo abaixo; teste `oTecladoContinuaAbrindoDepoisDeUmaMudancaDeConfiguracao` (IME real) | Relato do dono no aparelho dele (v1.0.6, 24/12/2026) — Issue #6 |

| BUG-066 | MÉDIA | A palavra **em composição** é perdida quando o editor reinicia a entrada (`onStartInput` com `restarting = true` — é o que a plataforma faz depois de uma mudança de configuração, e o que um aplicativo faz ao chamar `restartInput`): digitar `ab`, girar o aparelho e digitar `c` deixa o campo com `c`, não `Abc`. Descoberto ao escrever o teste do BUG-065 (antes dele o processo morria, então ninguém chegava a ver isto) | **Corrigido no código — aguardando validação do dono.** Mecanismo: `MotorDeDigitacao.iniciarEntrada` chamava `limparComposicao()`, que só esquece o buffer local, e **não** `sessao.encerrarComposicao()`; a região de composição do editor continuava viva com a palavra antiga e o primeiro `setComposingText` da palavra nova a substituía. Agora encerra antes de esquecer. Teste `reiniciar a entrada nao deixa a composicao antiga viva` | Descoberto pela verificação do BUG-065 (24/12/2026) — Issue #7 |
| BUG-067 | ALTA | *"Diversas vezes o corretor não funciona; como se às vezes estivesse ativado e às vezes não"*, primeira causa: o corretor inteiro **esperava o segundo idioma**. `ProvedorDeLexico.lexico()` devolvia o composto apenas se o *último* idioma pedido já estivesse pronto, e o IME pede o principal e depois o outro (`onStartInput` com sugestões bilíngues, que é o padrão): o português ficava sem sugestão **e** sem autocorreção enquanto o `en.txt` carregava — e, se o asset do inglês faltasse, para sempre, sem nenhum sinal no teclado | **Corrigido no código — aguardando validação do dono.** `lexico()` passou a devolver o conhecimento carregado assim que **qualquer** idioma estiver pronto (quem pergunta por idioma é `Lexico.estaCarregado`, e é isso que os motores consultam). Testes `pedir o segundo idioma nao desliga o lexico do primeiro` e `um asset do segundo idioma ausente nao derruba o corretor do primeiro` | Relato do dono (24/12/2026) |
| BUG-068 | ALTA | *"Várias vezes quando estou digitando ele simplesmente não sugere nada"*, segunda causa: **a faixa ficava vazia no meio de uma palavra**. Enquanto o usuário escrevia `descul`, `ningu`, `realme`, `enqu`, nenhuma candidata aparecia, porque as letras que faltam para `desculpa`/`ninguém`/`realmente`/`enquanto` são **inserções** (custo 1,0 cada) e ficam fora do orçamento da busca por edição (1,15 para uma consulta de 5 letras). O teclado não tinha nenhum caminho de *completude*, só de *correção* | **Corrigido no código — aguardando validação do dono.** `Lexico.completar` desce a trie pelo prefixo e devolve os terminais por frequência (`ArvoreDePalavras.completar`, teto de 6 000 nós, 1,4 µs medido); o provedor usa isso como chip de completude antes das correções. Testes `digitar uma palavra do lexico sempre mostra alguma chip` (1500 palavras × todos os prefixos, faixa vazia = falha) e `o comeco de uma palavra e completado com a palavra inteira` | Relato do dono (24/12/2026) |
| BUG-069 | MÉDIA | A faixa mostrava as pastilhas da **frase anterior**: `CacheDeSugestoes` guardava a resposta por (palavra, idioma, limite, bilíngue, antecessor da regra de ambiguidade) e não pela palavra que veio antes. Digitar `bo` depois de `oi` e digitar `bo` depois de `casa` devolvia a mesma lista — e, com a continuação de frase, a sugestão aprendida de um contexto aparecia no outro | **Corrigido no código — aguardando validação do dono.** A palavra anterior entrou na chave do cache. Teste `a mesma palavra em outro contexto nao reaproveita a frase anterior` | Revisão desta tarefa (25/12/2026) |
| BUG-070 | MÉDIA | Respostas velhas sobreviviam ao mundo mudar: a faixa **não se atualizava** quando o léxico terminava de carregar (ficava vazia até a próxima tecla, e um campo aberto e parado parecia um teclado sem corretor), e o cache não era descartado quando uma palavra pessoal ou uma frase aprendida mudava | **Corrigido no código — aguardando validação do dono.** `TecladoExpansor.onCreate` coleta `ProvedorDeLexico.estado` e, em `Pronto`, invalida o cache e chama `motor.atualizar()`; o provedor descarta o cache quando a identidade do conjunto pessoal muda ou quando a versão do modelo de frases muda. Teste `aprender uma frase nova invalida o cache` | Revisão desta tarefa (25/12/2026) |
| BUG-071 | ALTA | *"Quando estou pra digitar a primeira letra em um campo de texto ou depois de um ponto final ele põe automaticamente a letra em maiúscula, isso está certo, porém ele não deixa eu tirar isso. Se eu quiser começar o texto com letra minúscula eu não consigo"*: a capitalização automática pintava as teclas em maiúscula e `MotorDeDigitacao.shiftTocado` só sabia **acrescentar** shift manual — o primeiro toque não mudava nada na tela, e a letra saía maiúscula de qualquer jeito (e o segundo toque, dentro dos 400 ms, caía no travamento de maiúsculas) | **Corrigido no código — aguardando validação do dono.** O ciclo passou a agir sobre o que está na tela: com a automática pintando, o primeiro toque a apaga naquele ponto (`capitalizacaoAutomaticaSuprimida`, que uma edição ou movimento de cursor descartam para a regra valer de novo na frase seguinte); dois toques rápidos no início da frase continuam chegando ao caps lock. Testes `no inicio do campo o toque no shift comeca o texto em minuscula`, `depois de um ponto final o toque no shift comeca a frase em minuscula`, `a capitalizacao automatica volta na frase seguinte ao pedido de minuscula`, `dois toques rapidos no inicio da frase ligam a trava` e `digitar uma letra entre dois toques no shift nao liga a trava` | Relato do dono no aparelho dele (v1.1.1, 25/12/2026) |

> **Quem declara um bug corrigido é o dono do projeto** (`AGENTS.md` §8). "Corrigido no código —
> aguardando validação do dono" quer dizer que existe correção e que existe teste que falha sem ela,
> mas que ninguém usou o teclado no aparelho do dono depois da mudança.

### BUG-054 — o shift de uma letra travava as maiúsculas

O que no código tornava isso possível, em três partes que se somavam:

1. **O ciclo do shift travava em qualquer segundo toque.** `MotorDeDigitacao.shiftTocado` ia de
   "um caractere" para "travado" na segunda chamada, sem prazo nenhum entre as duas. Medido no
   emulador: um toque seguido de letras produz `Bc` (certo), mas **dois toques com 900 ms de
   intervalo** produziam `BC` — trava.
2. **O primeiro toque não mudava nada na tela quando a frase já começava em maiúscula.** O estado
   que a view recebia (`estadoDeMaiusculasAlterado`) misturava três coisas — shift manual, trava e
   capitalização automática — num único booleano, e o ícone só trocava na trava
   (`VistaDoTeclado.iconePara`). Num campo vazio ou depois de ponto final as teclas **já** estavam
   em maiúscula pela capitalização automática: o usuário toca no shift, não vê mudança nenhuma,
   toca de novo para "ativar" e cai no item 1 — daí a frase inteira em maiúscula.
3. **A caixa ia pronta dentro da tecla.** `LayoutsDoTeclado.letra` gravava em `AcaoDaTecla.Texto` a
   mesma letra que desenhava no rótulo, e `MotorDeDigitacao.digitarCaractere` só sabe **aplicar**
   maiúscula, nunca rebaixar. Bastava a view achar que o shift estava ligado enquanto o motor
   achava que não (um redesenho atrasado entre o toque e a tecla basta) para saírem maiúsculas que
   o motor não tinha como corrigir.

A correção separa as três: o segundo toque só trava dentro de
`MotorDeDigitacao.JANELA_DO_TOQUE_DUPLO_MS` (400 ms) e fora dele desarma; o estado do shift é
anunciado em três valores, com `momentaneaAtiva` escolhendo o desenho `SHIFT_FILLED` e a trava
escolhendo `SHIFT_LOCKED` (seta preenchida **com barra embaixo**); e a tecla de letra passou a
mandar sempre a letra base, deixando a caixa para o motor decidir.

---

### BUG-060 — o `⌫` com texto selecionado apagava a letra de trás

O que no código tornava isso possível, em duas partes que se somavam:

1. **O motor de digitação nunca soube que existia seleção.** `SessaoDeEntrada` só expunha
   `inicioDaSelecao`, e `SessaoDeEntradaAndroid.aoSelecaoDoEditor` guardava apenas o `newSelStart` de
   `onUpdateSelection` — o `newSelEnd` era descartado. `textoSelecionado()` existia na interface e não
   era chamado por ninguém. Toda decisão de apagar era, portanto, a mesma com e sem seleção.
2. **As duas primitivas de exclusão excluem a seleção.** `deleteSurroundingText` e
   `deleteSurroundingTextInCodePoints` agem em torno do cursor e, por contrato da plataforma, não tocam
   na seleção. Com `dia` selecionado em `bom dia`, o `⌫` apagava o espaço (o caractere antes do início
   da seleção), deixava `dia` destacado na tela e ainda deixava a previsão de cursor do motor
   deslocada — a origem do "apaga letra que não devia" e da sensação de que a tecla não respondeu.

A correção separa as duas coisas: `SessaoDeEntrada` ganhou `temSelecao` e `apagarSelecao()`, o motor
apaga a seleção **primeiro** (nas duas fases do apagar) e a previsão de cursor passou a considerar que
o texto digitado substitui a seleção inteira (`commitText("")` é o único caminho público que apaga
exatamente a seleção). Como o aplicativo pode selecionar texto sem aviso prévio, `temSelecao` pergunta
ao editor quando a predição não vale.

### BUG-062 — a tecla `⌫` que "não clicava"

Duas causas no despacho do toque, ambas em `VistaDoTeclado`:

1. **A repetição morria no escorregão.** `tratarMovimento` cancela a pressão quando o dedo sai da
   tecla (comportamento correto do Gboard) e, junto, cancela o `postDelayed` da repetição. Quando o
   dedo voltava, o estado de cancelamento era desfeito mas nada reagendava a repetição: segurar o `⌫`
   com o dedo apoiado apagava uma letra e parava.
2. **O cancelamento era irreversível para o levantar.** `resolverPonteiroSolto` descartava o toque
   olhando `estado.cancelado`, que só é atualizado nos `MOVE`. Um dedo que saísse da tecla e voltasse
   sem gerar outro `MOVE` — o caso comum de quem toca depressa — tinha o `⌫` descartado mesmo soltando
   em cima da tecla.

A correção reagenda a repetição na volta e usa uma regra só (`pontoPertenceATecla`: retângulo da tecla
crescida em meia altura) para decidir tanto o deslize que cancela quanto o **ponto onde o dedo soltou**,
que é quem decide o toque.

### BUG-064 — a tecla certa digitava outra letra

O popup de acentos é desenhado **centrado na tecla**: com 6 alternativas e uma tecla de ~33 dp, a
faixa tem ~198 dp e a casa que fica debaixo do dedo quando ela abre é a do **meio** — para `a`, é
`ã`. O desvio que escolhia a casa mudava com **6 dp** de deriva (`DERIVA_DO_POPUP_DP`), que é menos
que o tremor natural de um dedo apoiado. Resultado: um toque de meio segundo em `a` saía `ã`, em `c`
saía `ć`, em `e` saía `ê` — sempre uma variante acentuada, nunca a letra da tecla. A letra base só
saía quando o dedo não se mexia **nada** (`selecionadoNoPopup = -1`).

A correção troca o critério por geometria: a seleção só começa quando o dedo percorre **meia casa do
popup** (`MEIA_CASA_DO_POPUP`), o mínimo que garante que a casa escolhida é outra — e não a que
estava sob o dedo no momento em que a faixa abriu. Tremor não escolhe variante; sair da casa, sim.

### BUG-065 — o teclado que não abria mais até reabrir o aplicativo

O relato (*"às vezes em alguns campos de texto o teclado não abre; eu clico e ele simplesmente não
abre, aí eu tenho que fechar o aplicativo e abrir de novo"*) não é o teclado se recusando a abrir: é o
**processo do teclado morrendo** dentro do `showSoftInput`. Três ocorrências no `logcat -b crash` do
Moto G47 (v1.0.6, 24/12/2026), todas iguais:

```
java.lang.IllegalStateException: The specified child already has a parent.
    You must call removeView() on the child's parent first.
    parent=android.widget.FrameLayout{... #102001e android:id/inputArea}
    at android.view.ViewGroup.addViewInner(ViewGroup.java:5301)
    at android.view.ViewGroup.addView(ViewGroup.java:5099)
    at android.inputmethodservice.InputMethodService.setInputView(InputMethodService.java:3374)
    at android.inputmethodservice.InputMethodService.updateInputViewShown(InputMethodService.java:3159)
    at android.inputmethodservice.InputMethodService.prepareWindow(InputMethodService.java:4106)
```

O que no código tornava isso possível, em três partes que se somavam:

1. **A plataforma reinfla o decor da janela do IME em toda mudança de configuração.**
   `InputMethodService.resetStateForNewConfiguration` → `initViews()` cria um `input_area` novo e faz
   `mInputView = null` — **sem desanexar** a view que estava no `inputArea` velho. O gatilho é
   qualquer campo "público" da `Configuration` (`ImsConfigurationTracker`): girar o aparelho, trocar
   o tamanho da fonte, o modo escuro do sistema, a densidade, o idioma. `res/xml/method.xml` não
   declara `configChanges`, então nada disso é dado como tratado pelo teclado.
2. **A próxima exibição entrega essa view ao `addView` da plataforma.**
   `updateInputViewShown()` vê `mInputView == null`, chama `onCreateInputView()` e passa o resultado a
   `setInputView()`, que faz `mInputFrame.removeAllViews()` no frame **novo** (vazio) e depois
   `mInputFrame.addView(view)`. Como a view ainda era filha do frame **velho**, `addView` lança — e o
   `IllegalStateException` mata o processo, que é o mesmo do aplicativo de gestão.
3. **O teclado guardava uma única view, ao contrário do que o contrato supõe.** O KDoc da própria
   plataforma diz que o método de entrada devolve *"a new instance of it when `onCreateInputView()` is
   called"*; `TecladoExpansor` guarda `vistaRaiz` e a devolvia como estava — reaproveitar é decisão
   deliberada (uma árvore por serviço, por latência), mas a view precisa voltar **sem pai**.

A correção desanexa a view em `TecladoExpansor.onCreateInputView` antes de devolvê-la
(`(raiz.parent as? ViewGroup)?.removeView(raiz)`). A árvore e todo o estado dela continuam os mesmos:
o que muda é só o frame em que ela é pendurada — o novo, criado pela plataforma.

Por que o sintoma parece aleatório: só um campo em que o usuário estava digitando quando a
configuração mudou vira vítima, e o crash não aparece na tela — o que se vê é o teclado que não abre
mais naquele aplicativo, porque o `InputMethodManager` do processo de destino conversa com um binder
morto. Reabrir o aplicativo refaz a conexão (e o serviço sobe de novo), que é exatamente o que o dono
descobriu fazer.

### BUG-008 — a tecla seguinte ao informe de seleção apagava a palavra (e o corretor junto)

O sintoma que o dono relata é o corretor: *"diversas vezes não funciona, como se às vezes estivesse
ativado e às vezes não"*. A causa não está no corretor — está no que ele recebe. A máquina de
digitação mantém a palavra em andamento num buffer próprio (`emComposicao`) e o publica no editor
como **região de composição**. Quem manda no texto, porém, é o editor.

O que no código tornava isso possível, em três partes que se somavam:

1. **A previsão local pode errar sem que o usuário tenha feito nada.** O motor prevê onde o cursor
   fica depois de cada edição; `onUpdateSelection` chega com uma posição diferente quando a
   previsão errou (um eco atrasado, um app que reescreve o texto, um campo que aplica
   maiúscula automática). `selecaoAlterada` tratava **toda** divergência como "o usuário moveu o
   cursor".
2. **A divergência zerava o buffer sem encerrar a região.** `limparComposicao()` esquecia
   `emComposicao` e a previsão do cursor, mas não chamava `sessao.encerrarComposicao()`: o editor
   continuava com `ca` como composição viva. A tecla seguinte mandava `setComposingText("s")`, que
   **substitui** a região inteira — o campo, que tinha `ca`, passava a ter `s`.
3. **O corretor perguntava por uma palavra que não existia mais.** `MotorDeDigitacao.atualizar`
   monta o pedido com `palavraAtual = emComposicao.toString()`. Com o buffer zerado no meio da
   palavra, a faixa deixava de ser "sugestões para o que estou digitando" e virava "correções da
   palavra anterior" ou "previsão da próxima palavra" — na prática, **nada** para a maioria dos
   casos. Era o "às vezes está ligado, às vezes não".

A correção inverte a autoridade: **o campo decide se o eco é mentira.**

* a divergência só descarta a composição quando o texto antes do cursor **não** termina com a
  palavra que estamos compondo; se termina, é eco atrasado e o buffer continua válido
  (`composicaoAindaEstaNoCampo`);
* quando a composição é mesmo descartada, `encerrarComposicao()` vai junto — é o que impede a região
  órfã de engolir a próxima letra;
* a região de composição passou a ser rastreada (`SessaoDeEntrada.regiaoDeComposicaoAtiva`): antes de
  escrever o buffer, o motor confere se o editor ainda reconhece aquela região e, quando não (um
  WebView que confirma a composição a cada tecla), **reancora** — apaga a palavra e a recoloca como
  composição, em vez de inserir `casa` depois de `casa` (`garantirComposicao`).

O mesmo padrão de "esquecer o buffer sem encerrar a região" existia em `iniciarEntrada` (BUG-066) e
está corrigido do mesmo jeito.

## 2. Corrigidos
### 2.1 Regras de digitação e expansão

| ID | Sev. | Defeito | Correção | Teste que protege |
|---|---|---|---|---|
| BUG-010 | BLOCKER | Ativação automática de comando nunca expandia | `MotorDeDigitacao` expande em espaço, pontuação e enter | `a ativacao automatica expande um comando quando o espaco e pressionado` |
| BUG-011 | ALTA | Comando em caixa mista (`/BomDia`) nunca expandia | `expandirComandoNoCursor` resolve o token real do cursor; usado pelo chip, pela expansão automática e pelo formulário | `um comando digitado em caixa mista ainda expande` |
| BUG-012 | ALTA | Chip de favorito inseria lixo no meio de um token | O chip substitui o token no cursor | `a pastilha de comando favorito substitui o token sendo digitado` |
| BUG-013 | ALTA | Desfazer não funcionava quando a correção veio na pontuação | `desfazerUltimaCorrecao` aceita separadores depois da palavra | `desfazer uma correcao feita na pontuacao restaura a palavra digitada` |
| BUG-014 | ALTA | Mover o cursor com palavra em composição corrompia o texto | `moverCursor` chama `encerrarComposicao()` | `mover o cursor encerra a regiao de composicao` |
| BUG-015 | MÉDIA | Segundo espaço descartado com "ponto por espaço duplo" desligado | Só o espaço inserido pela pontuação inteligente é consumido | revisão estática |
| BUG-016 | BAIXA | Gatilho com acento era tratado como comando | `DetectorDeTokenDeComando` aceita só `a-z 0-9 _ -` | `um token acentuado nunca e tratado como comando` |
| BUG-017 | BAIXA | Primeira tecla do campo perdia a letra (`bom` → `om`) | Seleção do editor é adotada como verdade e a composição é mantida | `a primeira tecla sobrevive ao primeiro informe de selecao` |

### 2.2 Espaçamento e pontuação

| ID | Sev. | Defeito | Correção | Teste que protege |
|---|---|---|---|---|
| BUG-020 | BLOCKER | Dois espaços depois de pontuação | `MotorDeDigitacao` não empilha espaço | `espaco depois de uma pontuacao que ja espacou nao acrescenta um segundo espaco` |
| BUG-021 | BLOCKER | Espaço automático no meio de e-mail/URL/decimal | `RegrasDeTexto.pontuacaoContinuaSintaxe` + perfil do campo | `a pontuacao inteligente nunca separa um email digitado em um campo de email`, `um numero decimal mantem o seu ponto` |
| BUG-022 | ALTA | Campo de e-mail recebia sugestão e autocorreção (`joao` → `joão` quebrava o endereço) | `PerfilDoCampo.sugestoesPermitidas`/`expansoesPermitidas` excluem e-mail | `um campo de email nunca autocorrige o endereco sendo digitado` |

### 2.3 Teclado, teclas e acessibilidade

| ID | Sev. | Defeito | Correção | Teste que protege |
|---|---|---|---|---|
| BUG-030 | BLOCKER | Busca dos painéis (emoji, comandos) impossível: teclado `GONE` com painel aberto | Painel de texto mantém as teclas vivas abaixo; o que o painel recusa é descartado (nunca cai no app de destino) | `buscaDeEmojiEAEditavelENuncaVazaParaOApp` |
| BUG-031 | ALTA | Shift não redesenhava os rótulos | `VistaDoTeclado.definirShift` reconstrói o layout | verificado no aparelho |
| BUG-032 | ALTA | Shift divergia entre view e motor depois de `?123` → `ABC` | `redefinirShift()` ao trocar de layout | revisão estática |
| BUG-033 | ALTA | Acentos além do primeiro inalcançáveis por leitor de tela | `ACTION_LONG_CLICK` abre o popup; itens publicados como nós | `toqueLongoExpoeAsOpcoesDeAcento` |
| BUG-034 | ALTA | Troca de idioma inacessível por leitor de tela | `ACTION_LONG_CLICK` na barra de espaço | falta TalkBack real (BUG-002) |
| BUG-035 | ALTA | Backspace contínuo apagava um caractere a mais ao soltar | `EstadoDoPonteiro` + limite de repetições | `TesteDaCadenciaDeApagamento` (teto da repetição, JVM) |
| BUG-036 | MÉDIA | Configurações "Emojis" e "quantos recentes" eram inertes | `teclaDeEmojiAtiva` no layout + limite aplicado; guarda ao abrir o painel | `desligar o emoji remove a tecla e entrega a largura dela a barra de espaco` |
| BUG-037 | MÉDIA | Reaplicar tema reabria o painel e apagava a busca | Recolorir sem chamar a abertura do painel | revisão estática |
| BUG-038 | BAIXA | Faixa de sugestões forçada aumentava a janela do teclado | Entra no cálculo da altura das teclas | revisão estática |
| BUG-009 | ALTA | Toque numa tecla às vezes não computa. Causas somadas no despacho do toque: **(a)** `indiceDaTeclaEm` devolvia -1 em **9,57%** da área da view (moldura de 8,75 dp e recuo lateral da linha ASDF) e `tratarPonteiroParaBaixo` descartava o ponteiro inteiro, sem digitar, vibrar ou destacar; **(b)** popup de acentos aberto por dedo nunca era dispensado por um toque novo, então um popup órfão deixava uma faixa do teclado inerte; **(c)** o estado de toque sobrevivia a esconder/mostrar o teclado e o `postDelayed` da pressão longa não era cancelado no detach, abrindo popup sem dedo nenhum; **(d)** cancelar por arraste era irreversível, mesmo com o dedo voltando para a tecla; **(e)** um re-layout da faixa de sugestões entre o DOWN e o UP fazia o índice guardado apontar para outra tecla; **(f)** 14 dp de deriva na barra de espaço matavam o espaço em silêncio | **Fechado pelo dono em 24/12/2026** (Issue #2 encerrada a pedido dele). Mecanismo de cada causa, na ordem acima: (a) `DetectorDeToque` resolve pela tecla mais próxima quando nenhuma contém o ponto; (b) qualquer toque fora do popup o dispensa; (c) `limparPressoes()` em `onDetachedFromWindow` e em `onWindowVisibilityChanged`; (d) `cancelado = false` quando o dedo volta para a tecla; (e) o estado guarda a **tecla**, não o índice; (f) o modo cursor morto vale como toque normal. Vibração, som, TalkBack real e desempenho seguem sob BUG-002 | `TesteDoDetectorDeToque` (7, JVM); `toquesRapidosEmSequenciaNaoPerdemNenhumCaractere`, `toqueNoRecuoLateralDoTecladoAindaDigitaATeclaMaisProxima`, `toqueQueSaiEDevolveParaATelaAindaDigita`, `toqueNaBarraDeEspacoComDerivaMinimaInsereEspaco` |

### 2.4 Privacidade, armazenamento e ciclo de vida

| ID | Sev. | Defeito | Correção | Teste que protege |
|---|---|---|---|---|
| BUG-040 | BLOCKER | Escrita não atômica e gravações fora de ordem podiam perder dados | `ArquivosAtomicos` (temporário único + `ATOMIC_MOVE`, revisão monotônica) | 30 testes de formato; atomicidade por revisão estática |
| BUG-041 | BLOCKER | Três leituras de disco na thread principal ao iniciar | Carga assíncrona nos três repositórios | revisão estática |
| BUG-042 | ALTA | Sugestão do corretor do sistema podia cair num campo de senha | `identificadorDaSessaoDoCampo` + `corretorDoSistemaPermitido` | revisão estática |
| BUG-043 | ALTA | Corretor do sistema consultado em campo com `NO_PERSONALIZED_LEARNING` | Guarda no perfil do campo | revisão estática |
| BUG-044 | ALTA | Painel de comandos abria em campo de senha pela barra de ferramentas | `expoeDadosDoUsuario` + guarda única em `alternarPainel`; botão escondido | revisão estática |
| BUG-045 | ALTA | Área de transferência lida a cada exibição do teclado | Leitura só quando o painel abre | revisão estática |
| BUG-046 | MÉDIA | Corretor do sistema morria após o primeiro `onDestroy` | `SuporteAoCorretorDoSistema` é de processo e não é fechado ali | revisão estática |
| BUG-047 | MÉDIA | Formulário de variáveis atrás de um painel; teclas iam para a busca | Fecha o painel antes e dá prioridade ao formulário no destino de texto | revisão estática |
| BUG-048 | MÉDIA | Revisão de gravação checada fora do lock permitia escrita antiga vencer | Condição avaliada dentro do lock | revisão estática |
| BUG-049 | BAIXA | `isAvailable()` do corretor na thread principal a cada palavra | Uma consulta por sessão de campo | revisão estática |

### 2.5 Documentação

| ID | Sev. | Defeito | Correção |
|---|---|---|---|
| BUG-050 | ALTA | `docs/INSTALLATION.md` mandava iniciar `...debug.TypeTestActivity`, classe que deixou de existir | Comando atualizado para `AtividadeDeTesteDeDigitacao` |
| BUG-051 | ALTA | Documentação citava classes e métodos com nomes que não existem mais (ex.: `TypingEngineTest`, `applyPanelLayout`, `fieldSessionId`) | Nomes alinhados ao código; regra em `AGENTS.md` §8 |
| BUG-052 | MÉDIA | Relatórios de auditoria/revisão se confundiam com o estado atual do projeto | Linha `ESTADO: VIVO`/`ESTADO: HISTÓRICO` no topo de cada documento + este registro |

### 2.6 Build, manifesto e aparelho

| ID | Sev. | Defeito | Correção | Teste que protege |
|---|---|---|---|---|
| BUG-053 | BLOCKER | `AndroidManifest.xml` apontava para `.ExpansorApp`, classe renomeada para `AplicativoExpansor`. **Build, testes de JVM e geração dos dois APKs passavam**; o app quebrava no aparelho com `ClassNotFoundException` | `android:name=".AplicativoExpansor"`; `tools/verificar.ps1` passou a validar **todas** as classes do manifesto do APK, não só a do serviço | `connectedDebugAndroidTest` (17 testes no emulador) |
| BUG-054 | MÉDIA | Após renomear a classe do serviço, o aparelho manteve `com.expansor.keyboard/.ime.ExpansorIme` em `enabled_input_methods`. O seletor de teclados passa a mostrar uma entrada inválida que **não aparece** nas configurações do sistema, porque o componente não resolve | `adb shell ime disable 'com.expansor.keyboard/.ime.ExpansorIme'` remove a entrada. Instalação limpa não é afetada; só quem tinha a versão antiga | verificado no Moto G47 (Android 16) |

Lição: nome de classe no manifesto é string — nenhum `.gradlew` valida. Só execução no aparelho ou
checagem dedicada revela. Ver `AGENTS.md` §7.

---

## 3. Riscos que já produziram bug (não repita)

Cada linha abaixo é uma forma de quebrar o produto **sem que o build acuse**. Estão em
`AGENTS.md` §4; esta é a origem histórica.

| Risco | O que acontece | Onde |
|---|---|---|
| Renomear campo `@Serializable` sem `@SerialName` | App abre com a lista de comandos vazia, sem erro | refatoração de 24/12/2026 |
| Renomear constante de enum persistida sem migração | Toda configuração do usuário volta ao padrão em silêncio | refatoração de 24/12/2026 |
| Trocar chave de DataStore ou nome de arquivo | Dados "desaparecem" na atualização | `RepositorioDeConfiguracoes` |
| Ler o dicionário sem `tools/fix-lexicon-folds.ps1` | Grafia sem acento vira "palavra conhecida" e nunca é corrigida | `docs/ARCHITECTURE.md` §6 |
| Duas gravações concorrentes sem revisão monotônica | Estado antigo sobrescreve o novo | BUG-040 |
