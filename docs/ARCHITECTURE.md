# Arquitetura do Expansor

Este documento descreve a arquitetura efetivamente implementada. Ele é escrito para quem vai
manter o código: explica por que cada peça existe, quais são os contratos entre elas e onde estão
as armadilhas do `InputMethodService`.

## 1. Visão geral

```
┌──────────────────────────────────────────────────────────────────────┐
│ AplicativoExpansor (Application)                                            │
│   └── ContainerDoApp  ── repositórios e motores, um por processo       │
│         ├── RepositorioDeConfiguracoes      (DataStore Preferences)          │
│         ├── RepositorioDeComandos       (JSON atômico em filesDir)       │
│         ├── RepositorioDeDicionarioPessoal (JSON)                      │
│         ├── ProvedorDeLexico          (assets → motores de palavra)    │
│         ├── ProvedorDeSugestoes      (ProvedorDeSugestoesDoMotor)     │
│         ├── MotorDeAutocorrecao      (MotorDeAutocorrecaoPorPolitica) │
│         ├── SuporteAoCorretorDoSistema (TextServicesManager, opcional)│
│         └── AreaDeTransferencia      (memória apenas)                 │
└──────────────────────────────────────────────────────────────────────┘
        │                                        │
        ▼                                        ▼
┌───────────────────────────────┐   ┌───────────────────────────────────┐
│ TecladoExpansor (InputMethodService)│   │ App de gestão (Compose/Material 3)│
│  ├── VistaDaFaixaDeSugestoes       │   │  Status, Comandos, Editor,        │
│  ├── VistaDaBarraDeFerramentas (5 ícones)    │   │  Configurações, Backup, Dicionário│
│  ├── VistaDoFormularioDeVariaveis          │   │  Onboarding                       │
│  ├── VistaDoTeclado (Canvas)     │   └───────────────────────────────────┘
│  ├── painéis (emoji, comandos, │
│  │   clipboard, ferramentas)   │
│  └── MotorDeDigitacao              │
└───────────────────────────────┘
```

Tudo roda em **um único processo**: o teclado e o app de gestão compartilham os mesmos
`StateFlow`s, então editar um comando no app reflete no teclado imediatamente, sem banco de dados
nem `ContentProvider`.

## 2. Camadas e regras de dependência

| Camada | Pacote | Pode depender de | Não pode depender de |
|---|---|---|---|
| Domínio | `core/model`, `core/expansion`, `core/text`, `core/input` | apenas Kotlin/JVM | Android UI, IME |
| Motores | `core/typing`, `core/lang`, `core/suggest` | `core/model`, `core/text`, `SessaoDeEntrada` | `android.view`, `InputMethodService` |
| Persistência | `core/store`, `core/backup`, `core/clipboard` | Android `Context`, DataStore | UI |
| IME | `ime/**` | tudo acima | Compose |
| App | `ui/**` | `core/**`, `ContainerDoApp` | `ime/**` (exceto cores do tema) |

A regra que mais importa: **`MotorDeDigitacao` não conhece Android UI**. Ele fala com o campo de texto
por `SessaoDeEntrada`, uma interface de 15 métodos. Isso permite testar digitação, autocorreção e
expansão de comando em testes JVM comuns (`SessaoDeEntradaFalsa`), sem emulador.

## 3. O teclado

### 3.1 Uma única View desenhada com Canvas

`VistaDoTeclado` é uma `View` que desenha todas as teclas em `onDraw` e trata todo o toque em
`onTouchEvent`. Não existe uma View por tecla.

Por quê:
- nenhum passe de layout por tecla, nenhuma alocação por toque;
- o estado de pressão é um `SparseArray<EstadoDoPonteiro>` (um por dedo), o que permite digitação
  rápida com vários dedos sem perder caractere;
- o desenho é feito com dois `Paint` reaproveitados.

A decisão de **qual** tecla o dedo acertou não fica na view: mora em `DetectorDeToque`
(`ime/keyboard/DetectorDeToque.kt`), Kotlin puro sem nenhum `android.*`. A view usa a mesma instância
para desenhar e para acertar o toque, e o teste de JVM varre essa instância pixel a pixel
(`TesteDoDetectorDeToque`). Duplicar a aritmética no teste foi exatamente o que escondeu o defeito
do Issue #2 por tanto tempo: o teste passava enquanto a produção devolvia "nenhuma tecla" em 9,57%
da área. Regra: **geometria que decide toque tem uma implementação só, e o teste usa a de produção.**

Custo aceito: uma View desenhada "à mão" não expõe nós de acessibilidade. Por isso a mesma classe
registra um `ExploreByTouchHelper` que publica **um nó virtual por tecla** com descrição, retângulo
e ação de clique. TalkBack lê e aciona as teclas normalmente, e o UiAutomator consegue encontrá-las
pelos mesmos rótulos.

### 3.2 Geometria

`MetricasDoTeclado.calcular(largura, altura, linhas, densidade)` deriva tudo do tamanho real da View:

```
sidePad  = 8,75dp       (margem em volta da grade, medida nas capturas)
gap      = 4,45dp       (horizontal, entre teclas da mesma linha)
rowGap   = 7dp          (vertical)
topPad   = 8,75dp       (margem acima da primeira linha)
bottomPad= 8,75dp       (margem abaixo da última linha)
rowHeight= (altura - topPad - bottomPad - rowGap*(linhas-1)) / linhas
largura da tecla = (largura - 2*sidePad - gap*(n-1)) / somaDosPesos * peso
```

Todos esses números saem de uma leitura pixel a pixel de `ref-teclado-1/2/3` (720 × 1600 px a
densidade 2,0) e são travados por `TesteDeGeometriaDoTeclado`; ver `docs/KEYBOARD_DESIGN.md`.

As teclas têm **pesos**, não larguras fixas: uma letra = `1.0`, shift = `1.575`, backspace = `1.58`,
espaço = `4.45`, enter = `1.58`. Isso reproduz as proporções do teclado de referência em qualquer
tela — nas capturas a unidade é 60,5 px e todas as linhas de todas as páginas fecham nela. As
linhas `ASDFGHJKL` usam dois espaçadores invisíveis de `0.434` para ficar centralizadas, como no
teclado de referência.

### 3.3 Layouts

`LayoutsDoTeclado` é 100% dado: `List<List<DefinicaoDeTecla>>` para cada modo (`ALPHA`, `SYMBOLS_1`,
`SYMBOLS_2`, `NUMERIC`). Cada `DefinicaoDeTecla` carrega rótulo, ação (`AcaoDaTecla.Texto` ou
`AcaoDaTecla.Especial`), peso, alternativas de toque longo e ícone opcional.

Os menus de acentuação vêm de `LayoutsDoTeclado.ACENTOS`:
`a → á à â ã ä å`, `e → é è ê ë`, `i → í ì î ï`, `o → ó ò ô õ ö ø`, `u → ú ù û ü`,
`c → ç ć`, `n → ñ`, `s → ś š`, `y → ý ÿ`, com versões maiúsculas quando o shift está ativo.

### 3.4 Gestos implementados

| Gesto | Comportamento |
|---|---|
| Toque | insere caractere (feedback haptic/som conforme configuração) |
| Toque longo em letra com acento | abre o popup de acentos; arrastar escolhe — o dedo precisa sair da casa em que desceu —, e soltar sem escolher digita a letra base |
| Toque longo em backspace | repete a cada 55 ms após 420 ms; do 11º tique em diante (≈ 1 s de dedo parado) apaga palavras inteiras a cada 120 ms; dedo que escorrega para fora e volta continua apagando |
| Arrastar na barra de espaço | move o cursor (um caractere a cada 9 dp) |
| Toque longo na barra de espaço | alterna o idioma (não insere espaço) |
| Dois toques rápidos na barra de espaço | troca o espaço por `. ` |
| Toque duplo em shift | caps lock |
| Toque em shift com a maiúscula automática ativa (início do campo, depois de ponto) | apaga a automática naquele ponto e a próxima letra sai minúscula; dois toques rápidos travam as maiúsculas |
| Deslizar para fora da tecla | cancela a tecla; quem solta **sobre** a tecla ainda digita (o levantar decide) |

### 3.5 Espaço reservado para a barra de navegação

A janela do IME se estende atrás da barra de navegação do sistema. Sem reservar esse espaço, a
fileira de baixo (`?123 , 😊 espaço . ⏎`) fica sob a área de gestos e um toque nela é tomado pelo
sistema — o gesto de voltar fecha o teclado em vez de digitar. Por isso o root do IME aplica
`paddingBottom` igual ao inset de `WindowInsetsCompat.Type.navigationBars()` (ou
`mandatorySystemGestures()`, o que for maior), o que aumenta a janela exatamente no tamanho do
inset e mantém todas as teclas acima dele.

### 3.6 Acessibilidade das teclas desenhadas

`VistaDoTeclado` publica **um nó virtual por tecla** (descrição, limites, clique, toque longo) e,
enquanto o popup de acentos está aberto, publica **os itens do popup no lugar das teclas** —
`getVisibleVirtualViews` troca a lista, `getVirtualViewAt` faz o hit-test no popup primeiro e o
clique de um item insere o caractere. Detalhes e evidência medida em
`docs/ACCESSIBILITY_VALIDATION.md`.

## 4. Motor de digitação (`MotorDeDigitacao`)

### 4.1 Região de composição

A palavra em digitação vive na **região de composição** do editor (`setComposingText`), como em
qualquer teclado de sistema. Vantagens: o editor sabe exatamente qual trecho pode ser substituído,
o sublinhado de composição funciona, e o `commitText` substitui a região sem precisar calcular
índices.

O `MotorDeDigitacao` mantém um espelho (`emComposicao`) porque o `InputConnection` é assíncrono — ler de
volta a cada tecla custaria uma IPC por caractere.

### 4.2 Autocorreção no commit, nunca por tecla

A decisão de corrigir acontece quando a palavra é **finalizada** (espaço, pontuação, enter). Por
tecla seria caro e faria a palavra "pular" enquanto o usuário ainda digita.

### 4.3 Predição de cursor

`SessaoDeEntradaAndroid` prevê a posição do cursor somando/subtraindo o que cada edição faz. Assim o
motor distingue "eco das minhas edições" de "o usuário moveu o cursor" sem uma IPC por tecla.
`onUpdateSelection` alimenta o valor autoritativo.

**Quando não há predição** (primeira edição do campo, ou logo após um `sendKeyEvent`), a seleção
reportada pelo editor é adotada como verdade e a palavra em composição é **mantida**. A primeira
versão descartava a palavra nesse caso, e o efeito era visível: digitar `bom` produzia `om`,
porque a tecla seguinte substituía a primeira letra. Há teste de regressão para isso
(`TesteDoMotorDeDigitacao.a primeira tecla sobrevive ao primeiro informe de selecao`) e a explicação no
`docs/TEST_REPORT.md` §4.

### 4.3.1 Seleção de texto

A seleção é uma região do campo com regras próprias, e o motor precisa saber que ela existe:
`SessaoDeEntrada.temSelecao` é alimentado por `onUpdateSelection` (as **duas** pontas: início e fim) e,
quando a predição não vale — campo recém-iniciado, `sendKeyEvent`, ação do editor —, é respondido
perguntando ao editor (`getSelectedText`). Chutar "não há seleção" nesses estados é o que fazia o `⌫`
apagar o caractere **antes** do texto selecionado e deixar a seleção na tela (BUG-060).

Com seleção:

- `⌫` apaga exatamente a seleção (`SessaoDeEntrada.apagarSelecao`, por `commitText("")`), tanto no
  toque quanto na fase de palavra do apagar segurado;
- uma letra ou pontuação digitada **substitui** a seleção, e a palavra em composição que o motor
  guardava é descartada — continuar a partir dela ressuscitaria letras que o usuário apagou;
- as regras que apagam "em volta do cursor" (ponto por espaço duplo, pontuação inteligente) ficam
  suspensas: o que elas querem apagar está atrás da seleção, fora do que o usuário escolheu.

`deleteSurroundingText` e `deleteSurroundingTextInCodePoints` **excluem a seleção** por contrato da
plataforma: nenhuma das duas serve para apagá-la.

### 4.3.1 Aprendizado do dicionário pessoal

O único aprendizado do teclado é local e explícito: quando o usuário **recusa** uma correção
(toca no chip com o que ele mesmo digitou), `MotorDeDigitacao` avisa `palavraDesconhecidaMantida(palavra)` e o
IME grava a palavra no dicionário pessoal. A condição é `perfil.aprendizadoPermitido &&
configuracoes.aprendizadoDePalavras`, a palavra precisa ter 3+ caracteres e ser feita de letras/apóstrofo/
hífen. Nunca dispara em campo sensível, numérico ou com `IME_FLAG_NO_PERSONALIZED_LEARNING`.

### 4.4 Expansão de comando é a única operação destrutiva

`expandirComando()` revalida tudo imediatamente antes de tocar no editor:

1. a conexão está viva?
2. o campo não é senha/numérico/URI?
3. o token exato (`/comando`, opcionalmente seguido de um espaço) ainda está imediatamente antes
   do cursor?

Se qualquer verificação falhar, retorna `false` e o texto fica intacto. Todo o replace acontece
dentro de um `beginBatchEdit`/`endBatchEdit`.

## 5. Motor de comandos e variáveis

- `DetectorDeTokenDeComando` reconhece `/comando` apenas quando o prefixo está em uma fronteira
  (início do campo, espaço ou `( [ { " '`) — `https://site/x` e `and/or` nunca são comandos.
- `IndiceDeComandos` indexa os comandos ativos por trigger normalizado; `correspondenciasDePrefixo` alimenta o
  painel e a política de "comando mais longo nunca é bloqueado por um mais curto".
- `InterpretadorDeVariaveis` interpreta `{{nome}}`, `{{nome=padrão}}` e as automáticas `{{data}}`,
  `{{data_hora}}`, `{{hora}}`, `{{ano}}`, `{{dia_semana}}`, `{{saudacao}}`. O que não casa com a
  gramática de nome é mantido literalmente. Nome reservado vence sempre: fica fora de
  `extrairEntradas` (nunca é perguntado) e, na renderização, tem precedência sobre o valor digitado
  e sobre o padrão. `{{saudacao}}` sai em caixa baixa — é fragmento de frase, e capitalizar é
  decisão do corpo do comando.
- `VistaDoFormularioDeVariaveis` preenche variáveis **dentro da janela do IME**, acima das teclas. O estado é
  independente do campo do app de destino: as teclas vão para o formulário (`DestinoDeTextoDoPainel`) e o
  texto do app só é tocado na confirmação — de novo com a mesma revalidação.

## 6. Motores de palavra

```
ProvedorDeLexico ──► Lexico (por idioma)
   assets/lexicon/pt_br.txt  "palavra\tfrequência"
   assets/lexicon/en.txt
   assets/lexicon/*_bigrams.txt (quando disponível)
   assets/lexicon/pt_br_context.txt  "palavra anterior\tvariante\tcontagem"
        ▲
        ├── ProvedorDeSugestoesDoMotor  → chips da barra de sugestões
        └── MotorDeAutocorrecaoPorPolitica   → decisão de corrigir no commit
RepositorioDeDicionarioPessoal ────────┘ (sempre aceito, nunca corrigido)
```

A política de autocorreção é conservadora por princípio: **palavra conhecida nunca é corrigida**.
Correção só acontece para palavra desconhecida, com margem de confiança que depende do nível
(`Moderada`/`Agressiva`), e nunca em palavras protegidas (CAIXA ALTA, CamelCase, com dígitos,
URL, e-mail ou comando). A restauração de acentos (`nao → não`) é o caso sempre permitido.

A única exceção documentada são as **palavras que se escrevem de duas formas** (`e`/`é`,
`esta`/`está`, `tem`/`têm`, `pais`/`país`): as duas grafias são palavras do dicionário, então a
pergunta "isto é palavra?" não decide nada. `ModeloDeAmbiguidade` guarda, por família de grafias,
as contagens `palavra anterior → variante` medidas em corpus, e `CorretorDeAmbiguidade` só troca
quando essa evidência é decisiva — com interruptor próprio (`Configuracoes.correcaoPeloContexto`)
e com a regra de nunca tirar acento de uma grafia que a curadoria declarou legítima. Detalhes em
[`AUTOCORRECTION.md` §3.1](AUTOCORRECTION.md).

Duas sutilezas aprendidas na validação de ponta a ponta (ambas travadas por teste):

* a etapa de **acentos roda antes** do portão bilíngue. O léxico inglês carrega ruído de corpus
  (`nao`, `voce`) e, com o portão na frente, a grafia sem acento ficava "protegida" para sempre;
* **os dados precisam deixar a regra funcionar**: se o léxico conhece `nao`, a política nunca a
  corrige. `tools/fix-lexicon-folds.ps1` remove grafias sem acento que o dicionário AOSP não
  reconhece quando existe uma grafia acentuada bem mais frequente — sem tocar em `e`/`é`,
  `esta`/`está`, `pode`/`pôde`, que são palavras diferentes.

`ProvedorDeCorretorDoSistema` é um **suplemento opcional**: quando o dicionário local não conhece a
palavra, o teclado consulta o corretor ortográfico do próprio Android (`TextServicesManager`),
com timeout e descarte de respostas obsoletas. Se o aparelho não tiver corretor, nada acontece.

## 7. Persistência

| Dado | Onde | Formato | Atomicidade |
|---|---|---|---|
| Configurações | DataStore Preferences | chave/valor tipado | transacional (DataStore) |
| Comandos | `filesDir/commands.json` | JSON (`ArquivoDeComandos`, `version`) | escrita em `.tmp` + `fsync` + rename |
$1
| Frases pessoais | `filesDir/frases_pessoais.tsv` | linhas `anterior<TAB>seguinte<TAB>contagem` | idem (gravação atrasada, no máximo uma vez a cada 4 s) |
| Backup | escolhido pelo usuário (SAF) | JSON versionado | idem |
| Histórico de digitação | **não existe** | — | — |
| Clipboard | memória do processo | lista limitada a 20 | — |

`RepositorioDeComandos` mantém a lista em memória atrás de um `StateFlow` e serializa as escritas com
um lock, para que duas edições rápidas não se percam. Um arquivo corrompido nunca "brica" o
teclado: é renomeado para `commands.json.corrupt` e a lista começa vazia.

## 8. Ciclo de vida do IME

| Callback | O que o Expansor faz |
|---|---|
| `onCreate` | monta o grafo, cria o `MotorDeDigitacao`, assina comandos e configurações |
| `onCreateInputView` | devolve a árvore de views, construída **uma vez** por serviço (barra, toolbar, teclado, painéis); ela é desanexada do frame antigo antes de voltar, porque a plataforma a pede de novo depois de cada mudança de configuração |
| `onStartInput` | calcula o `PerfilDoCampo` (campo seguro? numérico? e-mail?), reinicia o motor, pré-carrega o idioma |
| `onStartInputView` | aplica aparência, começa a observar o clipboard |
| `onUpdateSelection` | alimenta o cursor previsto; reinicia a composição se o cursor foi movido |
| `onFinishInput` | encerra a composição, fecha painéis e o formulário |
| `onFinishInputView` | para de observar o clipboard |
| `onDestroy` | cancela o escopo do serviço e fecha o corretor ortográfico |
| `onEvaluateFullscreenMode` | sempre `false`: o teclado é inline também no modo paisagem |

Nada é recriado ao trocar de campo — nem depois de uma mudança de configuração: a mesma árvore de
views é reaproveitada. A plataforma, porém, reinfla o decor da janela em
`resetStateForNewConfiguration` (girar o aparelho, tamanho da fonte, modo escuro do sistema) e
esquece `mInputView` **sem desanexar** a view do `inputArea` antigo. Devolvê-la ainda presa ao frame
antigo fazia o `addView` do frame novo lançar `IllegalStateException: The specified child already has
a parent` e matava o processo do teclado (BUG-065); por isso `onCreateInputView` desanexa a view
antes de devolvê-la.

## 9. Regras de privacidade que a arquitetura impõe

- **Sem permissão `INTERNET`**: nenhum código deste app consegue abrir socket, por construção.
- Campos seguros (`PerfilDoEditor.ehSeguro`) desligam sugestões, autocorreção, expansão e
  aprendizado no motor — não é uma checagem de UI, é o `PerfilDoCampo` que os motores consultam.
- `IME_FLAG_NO_PERSONALIZED_LEARNING` marca `PerfilDoCampo.semAprendizadoPersonalizado`.
- Nenhuma frase digitada é persistida. Crescem dois dados, os dois no aparelho: o dicionário
  pessoal (ação explícita do usuário) e o modelo de frases pessoais — pares de palavras vizinhas com
  a contagem de cada par, nunca a frase, nunca o campo de origem (ver `AUTOCORRECTION.md` §6.1).
- Nenhum `Log` recebe conteúdo de campo de texto.

## 10. Decisões e alternativas descartadas

| Decisão | Alternativa descartada | Motivo |
|---|---|---|
| IME do zero em Kotlin | Forkar HeliBoard | HeliBoard exige NDK 28 + `compileSdk 37`; o NDK contém justamente dicionário, proximidade e bigramas. Sem NDK, o fork não sugere nada. |
| IME do zero em Kotlin | Forkar FlorisBoard | Apache-2.0 conveniente, mas **sem autocorreção implementada** (roadmap 0.6): sobraria escrever o motor e ainda aprender 60 mil linhas alheias. |
| IME do zero em Kotlin | AnySoftKeyboard | NDK 29 + AGP 9.4.1; mesma barreira, com base mais antiga. |
| View desenhada com Canvas | `KeyboardView` do framework | Deprecado, sem controle de tema/popup e sem o desenho exato do teclado de referência. |
| View desenhada com Canvas | uma View por tecla | Layout e dispatch por toque custam mais caro em digitação rápida. |
| Assets de palavra em texto | formato binário `.dict` do AOSP | O `.dict` exige portar o decoder (~1.000 linhas) para economizar ~2 MB; o texto simples é auditável e suficiente. |
| DataStore para configurações | SharedPreferences | DataStore é transacional, tipado e não bloqueia o IME na escrita. |
| JSON para comandos | Room | O volume é de dezenas/centenas de itens; um arquivo atômico é mais simples e mais rápido de carregar no `onCreate`. |
| Compose no app de gestão | Views/XML | O app de gestão se beneficia de estado declarativo; o teclado, que precisa de latência, não usa Compose. |

## 11. Área de conteúdo: teclas, painéis e a forma da janela

`TecladoExpansor` monta uma coluna: barra de ícones → faixa de sugestões → **área de conteúdo**
(`FrameLayout` com `VistaDoTeclado` embaixo e `hospedeiroDoPainel` por cima). Os ícones de
configuração ficam em cima e as recomendações logo abaixo deles, coladas nas teclas que completam
(decisão do dono, v1.0.3).

* Painel que **só lista** (comandos, transferência, ferramentas): ocupa a área inteira, as teclas
  ficam `GONE` e `interativa = false`.
* Painel que **recebe texto** (`DestinoDeTextoDoPainel`: busca de emoji, busca de comando): as teclas
  continuam vivas na parte de baixo e o painel ocupa `ALTURA_DO_PAINEL_DE_DIGITACAO_DP` (220 dp) acima
  delas — a janela do IME cresce na mesma medida. O motivo é de plataforma: um `EditText` dentro
  da janela do IME não tem método de entrada próprio e nunca receberia uma tecla; quem alimenta o
  campo é o próprio teclado, via `DestinoDeTextoDoPainel`. `TecladoExpansor.aoDigitarTexto` e `aoTeclaEspecial` entregam a
  tecla ao sink e, quando ele não a consome, **descartam** — nada cai no app de destino.
* Quem decide se as teclas aparecem **naquele momento** é o painel, por
  `DestinoDeTextoDoPainel.usaAsTeclas`. O seletor de emoji começa sem teclas; tocar na busca as
  chama e ele se recolhe à banda de 220 dp acima delas. A troca avisa o IME por
  `EventoDePainel.RecalcularLayoutDoPainel`, que roda `aplicarLayoutDoPainel()` **sem** reabrir o
  painel (reabrir apagaria a consulta sendo digitada, BUG-037).
* Um painel com `PainelDoTeclado.ocupaAColunaInteira` (o seletor de emoji com a grade à mostra) leva
  também a barra de ícones e a faixa de sugestões: as duas ficam `GONE`, a altura delas passa para o
  painel e a janela do IME continua **do mesmo tamanho** que tinha com o teclado na tela — o
  aplicativo não perde uma linha e a grade ganha ~74 dp de emojis.
* `aplicarLayoutDoPainel()` é o único lugar que mexe nessas alturas; ele é chamado ao abrir/fechar
  painel, ao mudar configuração e em `onStartInput`.
* Back fecha o painel antes de esconder o teclado (`TecladoExpansor.onKeyDown`).

## 12. Persistência: atomicidade e ordem

`ArquivosAtomicos.gravarTexto` grava em um temporário **único**, sincroniza com `fd.sync()` e move sobre
o alvo com `StandardCopyOption.ATOMIC_MOVE` (fallback: `renameTo`). Não existe mais o
`delete()` antes do rename — o alvo nunca fica ausente. Um monitor por caminho serializa
escritores do mesmo arquivo.

Os repositórios (`RepositorioDeComandos`, `RepositorioDeDicionarioPessoal`) publicam o estado na
`StateFlow` de forma síncrona e gravam em `escopoDoApp` (IO), com uma **revisão monotônica**: só a
revisão mais nova chega ao disco, para que uma gravação atrasada não ressuscite o estado antigo.
A carga inicial também é assíncrona, e uma edição feita antes dela terminar vence a leitura.
`RepositorioDeConfiguracoes` começa nos padrões e é preenchido pelo coletor do DataStore.
