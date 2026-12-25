# Desempenho — números medidos

Nada aqui é estimado. Cada linha diz **onde** foi medido; leia isso antes de comparar com o seu
telefone, porque o emulador é x86_64 e roda em um PC, e o Moto G47 é ARM.

| Ambiente | Uso neste documento |
|---|---|
| Emulador API 35 (google_apis, x86_64, 1080×2340, 420 dpi, 2 GB) | tamanho do APK, memória, tempo de abertura, tamanho do teclado na tela |
| JVM do desktop (JDK 17 Temurin) em `:app:testDebugUnitTest` | latência do motor de sugestão e carga do léxico |

Como reproduzir as medições de JVM (elas imprimem os números no relatório do teste):

```bash
./gradlew :app:testDebugUnitTest --tests "com.expansor.keyboard.lang.TesteDeDesempenhoDoLexico"
# os valores saem em app/build/test-results/testDebugUnitTest/TEST-...TesteDeDesempenhoDoLexico.xml
```

---

## 1. Tamanho

| Artefato | Tamanho | Observação |
|---|---|---|
| `app-release.apk` | **2,82 MiB** (2 959 302 bytes) | minify + shrink, assinado com a chave de depuração (fallback documentado) |
| `app-debug.apk` | 12,33 MiB (12 930 114 bytes) | sem shrinking; é o build usado nos testes de dispositivo |
| `assets/lexicon/` | 2,64 MB (2 640 884 bytes) | 5 arquivos de texto (palavras, bigramas e o contexto das palavras ambíguas, pt-BR e inglês) |
| `assets/lexicon/pt_br_context.txt` | 647 KB | 370 famílias de palavras ambíguas, 42 214 linhas, gerado por `tools/build-context.ps1` |
| `assets/emoji/emojis.json` | 120 KB | catálogo com nomes e palavras-chave em português |

Sem código nativo, sem fontes embarcadas, sem imagens de emoji: os glifos vêm da fonte do sistema.

---

## 2. Memória (emulador, com o teclado na tela dentro do app Configurações)

| Medida | Valor | Como foi medido |
|---|---|---|
| PSS total do processo (release) | ~104 MiB | `adb shell dumpsys meminfo com.expansor.keyboard` |
| *Java heap* vivo (release) | ~7,5 MiB | idem |
| Léxico carregado (pt + en, com o contexto das ambíguas), heap após GC | 8,60 MB | `TesteDeDesempenhoDoLexico`, `Runtime.heapDelta` |
| Léxico — estimativa estrutural | 5,61 MiB | soma dos arrays (trie + bigramas) calculada no teste |
| Contexto das palavras ambíguas (pt) | ~2 MB | 26 321 contextos; as chaves (`palavra anterior`) são compartilhadas entre famílias |

> **Por que o PSS é alto no emulador:** o *native heap* domina (~85 MiB) e é o ART do emulador
> x86_64 (JIT, arenas, imagem de boot compartilhada). Em aparelho ARM com o app instalado pelo
> Play/AOT esse número é muito menor. A medida que importa para o motor é a do léxico: **8,6 MB**
> para os dois idiomas com o contexto das palavras ambíguas, carregados uma vez, fora da thread
> principal.

---

## 3. Latência do motor (JVM de desktop, assets reais)

| Operação | Média | Pior caso | Observação |
|---|---|---|---|
| `sugerir` (máx. 3 sugestões) | **87,6 µs** | 849 µs | 2 000 consultas, 99% devolveram algo |
| `sugerir` (máx. 8 sugestões) | 93,1 µs | 901 µs | o teto de 6 chips do produto está no meio |
| `contem` | ~0,30 µs | — | 3,37 milhões de consultas/s |
| `preverProxima` (bigrama) | 0,39 µs | — | 40 000 chamadas |
| Carga do léxico pt + en (frio) | **469 ms** | — | fora da thread principal, uma vez por processo |

Alvo do projeto: **menos de 5 ms por consulta**. O pior caso medido é **0,9 ms**, com o motor
inteiro em Kotlin puro e sem IO.

**O que acontece a cada tecla** (era uma promessa imprecisa na versão anterior deste documento,
corrigida depois da revisão de desempenho):

* o motor de sugestões **é** consultado a cada letra — é assim que a faixa acompanha a palavra
  sendo digitada —, mas com dois cortes: quando o dicionário já conhece a palavra, a busca difusa
  no trie é pulada por inteiro (`ProvedorDeSugestoesDoMotor.palavraAtual`: `if (conhecida) emptyList()`),
  e o resultado é guardado por palavra (`CacheDeSugestoes`). O caminho caro só é pago para palavra
  desconhecida ou incompleta;
* o desenho da faixa é adiado e agrupado: os três retornos que a podem atualizar (chip de comando,
  sugestões, desfazer) passam por `TecladoExpansor.renderizarFaixa`, que agenda **um único** render por
  frame em vez de três;
* a autocorreção continua decidida **só no commit da palavra** (espaço, pontuação, enter).

O cache de sugestão é indexado pela palavra: cada letra nova é uma chave nova, então ele serve
para repetir a mesma palavra, não para acelerar a digitação dela. Isso está medido acima (0,3 µs
para `contains`, 88 µs para uma consulta completa).

> Ressalva honesta: números de JVM não são números de ART. O que eles provam é a *ordem de
> grandeza* e a ausência de custo escondido (IO, lock, alocação); a validação final é no aparelho
> (ver §6).

---

## 4. Inicialização do app administrativo (emulador, APK release)

| Situação | `TotalTime` |
|---|---|
| Primeira abertura após `force-stop` (frio) | **1 371 ms** |
| Abertura seguinte (morno) | 864 ms |

O app administrativo é Compose/Material 3; ele não participa do caminho do teclado. O teclado em
si não tem "abertura" no sentido de inflar uma árvore nova: a view é criada uma única vez e
`onStartInputView` apenas reaplica tema e layout. **Isto era meia verdade** até a revisão de
desempenho: ao subir o processo do teclado, três leituras de disco aconteciam na thread principal
(DataStore das configurações com `runBlocking`, `commands.json` e `personal_dictionary.json` lidos
no construtor dos repositórios). Hoje:

* `RepositorioDeConfiguracoes` começa com os padrões e é preenchido pelo coletor assíncrono do DataStore;
* `RepositorioDeComandos` e `RepositorioDeDicionarioPessoal` carregam em `escopoDoApp` (IO) e só publicam
  quando a leitura termina (uma edição feita antes disso vence a leitura, por revisão monotônica);
* a gravação é atômica (`ArquivosAtomicos`: arquivo temporário único + `ATOMIC_MOVE`) e só a revisão
  mais nova chega ao disco; a checagem de "esta revisão ainda é a mais nova" roda **dentro** do
  `synchronized` por arquivo (é um monitor, não um `Mutex` do kotlinx — a versão anterior deste
  documento dizia `Mutex` e a auditoria flagrou a imprecisão).

O custo de inicialização do processo não foi medido depois dessa mudança; o que dá para afirmar
é que nenhuma dessas três leituras acontece mais na thread principal.

---

## 5. Geometria na tela (1080 px de largura, 420 dpi)

| Medida | Valor |
|---|---|
| Altura da janela do teclado | 882 px = **336 dp** (inclui a área da barra de navegação do sistema) |
| Faixa de sugestões | 78 px = 30 dp |
| Barra de ícones | 89 px = 34 dp |
| Área das teclas | 588 px ≈ 224 dp (5 fileiras de 94 px + 4 vãos de 18 px + margens) |
| Tecla | 93 × 94 px ≈ 35 × 36 dp (10 colunas) |
| Espaçamento horizontal entre teclas | 12 px ≈ 4,6 dp |
| Espaçamento vertical entre fileiras | 18 px ≈ 6,9 dp |
| Margem lateral | 23 px ≈ 8,8 dp |

Os valores vêm de `TemaDoTeclado.kt` (`MetricasDoTeclado`) e foram conferidos contra as três
capturas do teclado de referência do dono do projeto, e no emulador contra os limites reais dos
nós de acessibilidade de cada tecla.

**Com um painel de busca aberto** (emoji, comandos) a janela cresce: as teclas continuam com a
altura acima e o painel ganha até **220 dp** em cima — 336 + 220 = **556 dp** no retrato deste
emulador (891 dp de altura de tela). Em tela baixa (paisagem) a altura do painel é reduzida por
`TecladoExpansor.alturaDoPainelDeDigitacaoDp` até o espaço que sobra, com piso de 120 dp; esse caso **não foi
medido**, só calculado.

---

## 6. O que ainda precisa ser medido no Moto G47

Estes números **não** foram medidos, e não vou inventá-los:

1. **Latência toque → caractere na tela.** Precisa de medição no aparelho (por exemplo com o
   *profileable* + `perfetto`/`atrace` ou com o modo de depuração de desenho). O que já se sabe:
   não há IO nem alocação no caminho do toque, e o commit de palavra custa uma consulta de ~0,1 ms.
2. **Jank do primeiro frame do teclado** ao aparecer (`FrameMetrics`/`JankStats`).
3. **PSS/consumo em repouso** com o teclado em primeiro plano por 10 minutos.
4. **Tempo de carga do léxico em ARM**, que deve ser maior que os 469 ms do desktop.

Como medir no aparelho, quando ele estiver disponível:

```bash
adb shell am start -W -n com.expansor.keyboard/.ui.AtividadePrincipal   # abertura do app
adb shell dumpsys meminfo com.expansor.keyboard                    # memória do processo
adb shell dumpsys gfxinfo com.expansor.keyboard framestats         # jank
```
