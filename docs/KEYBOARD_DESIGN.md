# Design do teclado (calibrado pelas capturas do teclado atual)

Este documento descreve o teclado **como ele foi implementado**, calibrado a partir das três
capturas de tela do teclado que o dono do projeto usava (`ref-teclado-1/2/3`). O critério de
sucesso declarado é: *"o mais parecido possível, principalmente no tamanho e nas posições"*.

## 1. Anatomia vertical

```
┌──────────────────────────────────────────────────────────────┐
│ toolbar                       34 dp  (4 ícones + a versão)   │
├──────────────────────────────────────────────────────────────┤
│ barra de sugestões            40 dp  (3 pastilhas)           │
├──────────────────────────────────────────────────────────────┤
│ margem superior              8,75 dp                          │
│ 1 2 3 4 5 6 7 8 9 0          ~36 dp  (linha de números)      │
│ q w e r t y u i o p          ~36 dp                          │
│  a s d f g h j k l           ~36 dp  (recuada ½ tecla)       │
│  ⇧ z x c v b n m ⌫           ~36 dp                          │
│ ?123 , 😊 [  espaço  ] . ⏎   ~36 dp                          │
│ margem inferior              8,75 dp                          │
└──────────────────────────────────────────────────────────────┘
```

A ordem das duas bandas é decisão do dono do projeto (v1.0.3): os **ícones de configuração em cima**
e as **recomendações logo abaixo deles**, coladas nas teclas que completam. A `TecladoExpansor`
monta a coluna nessa ordem (`construirVistaRaiz`), e `aFaixaDeSugestoesFicaAbaixoDaBarraDeFerramentas`
(Android, emulador/aparelho) falha se elas trocarem de lugar.

Altura total nos presets (`AlturaDoTeclado`); a área das teclas é o preset menos a barra e a
toolbar:

| Preset | Total (dp) | Teclas (dp, 5 linhas) |
|---|---|---|
| **Compacto (padrão)** | **298** | **~36** |
| Pequeno | 320 | ~40 |
| Médio | 342 | ~45 |
| Alto | 366 | ~49 |
| Extra alto | 394 | ~55 |

O preset padrão é o que reproduz as capturas. Medindo `ref-teclado-2` (720 × 1600 px, densidade
2,0 — tela de 360 dp, que é o aparelho do dono): toolbar de 34 dp, margem de 8,75 dp em volta da
grade, linhas de 36,5 dp e vãos de 7 dp entre linhas, o que dá **262 dp de teclado visível**. Como
a barra de sugestões é um requisito deste projeto (nas capturas ela não aparece porque o campo
estava vazio), ela entra na coluna: 262 + 40 ≈ **302 dp**, e o preset **Compacto** de 298 dp é o que
chega mais perto disso — **224 dp de área de teclas** para as mesmas cinco linhas, ou seja 36 dp por
linha contra os 36,5 dp da referência (2 % de diferença).

A faixa nasceu com 30 dp e subiu para **40 dp** na v1.0.5 (as pastilhas encostavam nas bordas da
banda). Cada preset cresceu os mesmos 10 dp, de modo que a **área das teclas não mudou**: 224 dp no
Compacto, antes e depois. Quem comprar o teclado mais alto compra teclas maiores, nunca faixa maior.

## 2. Larguras (pesos)

Cada linha é normalizada pela soma dos pesos:

```
largura(tecla) = (larguraTela − 2·sidePad − (n−1)·gap) / Σpesos × peso
sidePad = 8,75 dp    gap = 4,45 dp    rowGap = 7 dp
```

Pesos medidos nas capturas (unidade = largura de uma tecla de letra, 60,5 px = 30,25 dp):

| Tecla | Peso | Em 360 dp de largura |
|---|---|---|
| letra | 1,00 | ~30 dp |
| shift | 1,575 | ~48 dp |
| backspace | 1,58 | ~48 dp |
| `?123` / `ABC` / `=\<` | 1,575 | ~48 dp |
| símbolo (páginas 1 e 2) | 1,00 | ~30 dp |
| vírgula / ponto / `<` / `>` | 1,00 | ~30 dp |
| emoji / `1234` | 1,00 | ~30 dp |
| espaço | 4,45 | ~134 dp (37 % da largura) |
| enter | 1,58 | ~48 dp |
| espaçador da linha ASDF | 0,434 | ~13 dp (invisível) |

Com esses pesos **todas as linhas de todas as páginas fecham na mesma unidade de 60,5 px** nas
capturas — é o que faz as colunas caírem umas sobre as outras. O espaçador de 0,434 (e não 0,75)
é o que mantém as teclas da linha `ASDFGHJKL` exatamente tão largas quanto as da linha `QWERTYUIOP`,
como na referência.

## 3. Layouts (idênticos às capturas)

### Alfabético

```
1 2 3 4 5 6 7 8 9 0            (opcional, ligado por padrão)
q w e r t y u i o p
a s d f g h j k l
⇧ z x c v b n m ⌫
?123  ,  😊  [ espaço: PT · EN ]  .  ⏎
```

### Números e símbolos — página 1

```
1 2 3 4 5 6 7 8 9 0
@ # $ _ & - + ( ) /
=\<   *  "  '  :  ;  !  ?   ⌫
ABC  ,  1234  [ espaço ]  .  ⏎
```

### Números e símbolos — página 2

```
~ ` | • √ π ÷ × § ∆
£ ¢ € ¥ ^ ° = { } \
?123   %  ©  ®  ™  ✓  [  ]   ⌫
ABC  <  1234  [ espaço ]  >  ⏎
```

Na página 2, `<` e `>` movem o cursor (um caractere por toque), exatamente como nas capturas.

### Numérico (acionado pela tecla `1234` ou por campos numéricos)

```
1 2 3 4 5 6 7 8 9 0
+ - × ÷ = % ( ) [ ]
=\<   ,  .  :  ;  !  ?   ⌫
ABC  <  0  [ espaço ]  >  ⏎
```

A tecla que abre esta página é de uma coluna só (~30 dp de largura), e o rótulo `1234` não cabia
nela: o texto atravessava as bordas e aparecia por cima da tecla vizinha. Ela é desenhada em **duas
linhas**, `12` sobre `34` (`LayoutsDoTeclado` pede a quebra no rótulo, `VistaDoTeclado` desenha uma
linha por linha). `TesteDeGeometriaDoTeclado` guarda a decisão: falha se o rótulo voltar a ser uma
linha só.

## 4. Toolbar

Cinco posições com peso igual, na mesma ordem das capturas:

| Posição | Conteúdo | Ação |
|---|---|---|
| 1 | grade 2×2 | painel de comandos |
| 2 | marca do Expansor (tecla com linhas crescentes) | abre o aplicativo de gestão |
| 3 | engrenagem | configurações |
| 4 | prancheta | área de transferência |
| 5 | `1.0.1` — o `versionName` do APK instalado | **nenhuma**: informa, não é botão |

A quinta posição foi do microfone (digitação por voz) até a versão 1.0.1. A voz saiu do teclado e
o lugar ficou com o número da versão, que é como o dono confere que o aparelho está rodando o APK
que ele acabou de compilar — o número vem de `VersaoDoApp`, que lê o `BuildConfig` gerado a partir
de `app/build.gradle.kts`, nunca de uma constante escrita à mão. O nome é sem o sufixo do build de
depuração (`-debug`), que não caberia na quinta parte da largura num aparelho de 390 dpi.

## 5. Paleta

Tema escuro (o das capturas):

| Token | Cor | Uso |
|---|---|---|
| `superficie` | `#1B1B22` | fundo do teclado, barra e toolbar |
| `fundoDaTecla` | `#2E2E38` | teclas de caractere e espaço |
| `teclaPressionada` | `#3E3E4A` | tecla pressionada |
| `fundoDaTeclaDeFuncao` | `#3B3A57` | shift, backspace, `?123`, `1234`, enter |
| `teclaDeFuncaoPressionada` | `#4B4A6C` | idem, pressionada |
| `rotulo` | `#EAEAF0` | letras e símbolos |
| `rotuloDeDica` | `#A9A9B8` | "PT · EN" na barra de espaço |
| `destaque` | `#A79BF2` (violeta) | chips de comando/desfazer, destaque |

Tema claro usa a mesma estrutura com `#EDECF3` de fundo, teclas brancas e funções `#D9D6EA`.

Contraste dos rótulos (WCAG): `#EAEAF0` sobre `#2E2E38` ≈ **12,9:1**; `#EAEAF0` sobre `#3B3A57`
≈ **9,8:1**; ambos acima de AAA (7:1). No tema claro, `#1A1922` sobre `#FFFFFF` = 15,3:1.

Sem bordas por padrão: o contraste entre `fundoDaTecla` e `superficie` já delimita as teclas, como
nas capturas. A opção "bordas das teclas" existe nas configurações para quem preferir.

### 5.1 Ícones das teclas

Todos os ícones são desenhados com caminhos em `DesenhosDeIcones`, numa grade 24×24 escalada para a
tecla — sem asset, sem busca de drawable por tecla, e a cor acompanha o tema.

**Exceção única:** o backspace usa a imagem `res/drawable-nodpi/ic_tecla_backspace.png` (64×64,
1,2 KB), arte escolhida pelo dono do projeto. Ela entra tingida com a cor do rótulo
(`PorterDuffColorFilter`), então continua correta no tema claro e no escuro; o caminho antigo
permanece como fallback para quem chamar o desenho sem a imagem. Ao trocar essa arte, mantenha o
arquivo quadrado e com o glifo centralizado: o desenho usa o menor lado do retângulo da tecla.

### 5.2 A tecla shift tem três estados — e três desenhos

O ciclo é o do teclado de referência, e cada estado tem um desenho próprio, porque é o desenho que
diz ao usuário em que modo ele está:

| Estado | Desenho (`IconeDeTecla`) | Como se chega | O que acontece |
|---|---|---|---|
| desligado | `SHIFT` — seta em contorno | padrão; também depois do caractere seguinte a um shift de uma letra; e **um** toque quando é a capitalização automática que está pintando as teclas | tudo em minúscula |
| **uma letra** | `SHIFT_FILLED` — seta preenchida | **um** toque, a partir do estado desligado | a próxima letra sai maiúscula e o shift se apaga |
| caps lock | `SHIFT_LOCKED` — seta preenchida **com barra embaixo** | **dois toques rápidos** (dentro de `MotorDeDigitacao.JANELA_DO_TOQUE_DUPLO_MS`, 400 ms) | todas as letras saem maiúsculas |

Um segundo toque **depois** da janela desarma o shift em vez de travar. Sem esse prazo, quem
tocasse de novo — porque no início de uma frase o primeiro toque não muda mais nada na tela — caía no
travamento e via a frase inteira em maiúscula. Era o que fazia o shift de uma letra parecer um caps
lock ligado (BUG-054).

**O ciclo age sobre o que está na tela, não só sobre o shift manual.** No início de um campo ou
depois de um ponto final é a capitalização automática que desenha as teclas em maiúscula; ali o
primeiro toque no shift é o *"esta letra quero minúscula"* e apaga a automática naquele ponto
(`capitalizacaoAutomaticaSuprimida`). Antes esse toque só sabia **acrescentar** shift manual, então
não havia como começar um texto em minúscula (BUG-071). O pedido vale para o ponto onde o shift foi
tocado: assim que o texto antes do cursor muda, a regra é recalculada do zero e a capitalização
automática volta sozinha na frase seguinte. No início da frase, dois toques rápidos continuam
chegando ao caps lock — o primeiro apaga a automática, o segundo trava.

A capitalização automática e o shift manual são **anunciados em separado** ao `TecladoExpansor`
(`estadoDeMaiusculasAlterado(maiusculaAtiva, travamentoAtivo, momentaneaAtiva)`): `maiusculaAtiva`
decide a caixa dos rótulos, e `momentaneaAtiva` escolhe entre `SHIFT` e `SHIFT_FILLED`. Sem essa
separação, um shift de uma letra seria indistinguível da automática, e o toque que desliga a
automática seria indistinguível de nada.

E a tecla de letra **sempre manda a letra base** (`AcaoDaTecla.Texto("a")`), mesmo desenhada como
`A`: quem decide a caixa é o motor, pelo estado dele. Quando a ação carregava a caixa do rótulo,
qualquer divergência entre o que a view desenhava e o que o motor acreditava mandava maiúsculas que
o motor não tinha como rebaixar.

## 6. Feedback e tempos

| Evento | Tempo/comportamento |
|---|---|
| Destaque da tecla | imediato (repintura síncrona no toque) |
| Pré-visualização da tecla | aparece no `ACTION_DOWN` |
| Janela de acentos | abre após **380 ms** de toque contínuo; a seleção só muda quando o dedo sai da casa do popup em que desceu — um tremor não escolhe variante (BUG-064), e soltar sem sair digita a letra base |
| Repetição do backspace | começa após **420 ms**; os **10 primeiros** tiques apagam **um caractere a cada 55 ms** e, a partir do 11º (≈ **1 s** de dedo parado), cada tique apaga **uma palavra a cada 120 ms**. No máximo 200 tiques, e o toque de soltura **não** apaga outro caractere. Dedo que escorrega para fora e volta **reagenda** a repetição: segurar continua apagando |
| Cancelamento | arrastar ~0,55 × altura da tecla para fora; **voltar para a tecla antes de soltar rearma o toque**, e a decisão final é do ponto onde o dedo **soltou** |
| Modo cursor na barra de espaço | ativa ao arrastar **14 dp**; move 1 caractere a cada **9 dp**; se o gesto terminar sem ter movido o cursor, a barra de espaço vale como um toque normal e insere o espaço |
| Idioma (toque longo no espaço) | 380 ms, sem inserir espaço |
| Ponto por toque duplo no espaço | dois toques em sequência, com espaço simples anterior a uma palavra; se o espaço anterior já existe (por exemplo depois de `.`), o segundo toque **não** empilha outro espaço |

### 6.1 Todo ponto do teclado acerta uma tecla

O acerto do toque é decidido por `DetectorDeToque` (`ime/keyboard/DetectorDeToque.kt`), Kotlin puro
que a view e os testes de JVM compartilham. Duas regras, nesta ordem:

1. **Dentro do retângulo da tecla, crescido em meio vão**, acerta essa tecla. A folga é o que faz o
   vão entre duas teclas pertencer a uma delas: as bordas crescidas se encostam exatamente, então
   não existe pixel morto entre teclas vizinhas.
2. **Fora de todas**, acerta a **mais próxima** (desempate pelo centro). É o que garante que a
   moldura de 8,75 dp em volta da grade, o rodapé sob o inset de navegação e o recuo lateral da
   linha ASDF também respondam. Antes dessa regra, 9,57% da área da view não fazia nada: o toque
   não digitava, não vibrava e não desenhava a tecla pressionada.

Os **espaçadores** — os recuos invisíveis da linha `ASDFGHJKL` — não digitam, mas um toque neles
acerta a letra mais próxima: quem mira o `a` pela coluna do `q` digita `a`. Nenhum ponto do teclado
fica sem resposta.

### 6.2 O apagar segurado muda de unidade

Quem segura o `⌫` meio segundo quer corrigir uma letra; quem continua segurando quer sumir com a
frase. Corroer letra por letra a 55 ms cada faria o segundo caso esperar dezenas de segundos por um
parágrafo, então o gesto tem duas fases (o mesmo comportamento do Gboard):

| Fase | Tiques | O que sai | Cadência |
|---|---|---|---|
| Caractere | 1º ao 10º | um caractere | 55 ms |
| Palavra | 11º em diante | a palavra anterior inteira (o espaço que a precede e ela) | 120 ms |

A troca é automática, e acontece em torno de **1 s** de dedo parado (420 ms do atraso inicial +
10 × 55 ms). A fase de palavra é mais **lenta** por tique, mas leva muito mais texto por segundo; o
intervalo maior existe porque cada tique custa uma leitura do campo e uma exclusão, e a
`InputConnection` é um IPC. Ele já foi 180 ms e o gesto parecia arrastado: o custo do IPC se soma ao
intervalo, então o que se via na tela eram saltos espaçados. A 120 ms ainda sobra folga entre a
leitura e a exclusão de um tique e o seguinte; abaixo de ~90 ms o tique chega antes de o campo
responder ao anterior.

A decisão de qual unidade cada tique usa mora em `CadenciaDeApagamento` (`ime/keyboard/`), Kotlin puro
que a view e `TesteDaCadenciaDeApagamento` compartilham — a view não roda na JVM, então uma regra de
tempo escrita dentro dela não teria teste. A unidade depende do **número** do tique, não do relógio:
um `postDelayed` atrasado muda a hora do tique, não a fase. A palavra apagada é a mesma regra do
`MotorDeDigitacao.apagarPalavra`, que apaga a palavra em composição **inteira** (antes encerrava a
composição e comia só uma letra).

### 6.3 O que o `⌫` apaga, em ordem

A ordem importa: cada passo existe porque um deles sozinho apagava a coisa errada.

| Ordem | Alvo | Quando |
|---|---|---|
| 1 | **o texto selecionado** | há seleção não vazia no campo (`commitText("")`) |
| 2 | **a palavra em composição**, um caractere | há palavra em composição |
| 3 | **um caractere antes do cursor** | caso comum |

O passo 1 é o que faltava: `deleteSurroundingText` e `deleteSurroundingTextInCodePoints` agem em
torno do cursor e **excluem a seleção** por contrato, então com `dia` selecionado em `bom dia` o `⌫`
apagava o espaço e deixava `dia` destacado (BUG-060). O passo 2 confere no campo que a palavra ainda
está lá antes de apagar `n` pontos de código — se o app de destino confirmou a região por conta
própria, ele cai no passo 3 em vez de comer um pedaço da palavra anterior.

O `⌫` **não** revoga autocorreção: corrigir não é provisório, e o apagar apaga (BUG-063, pedido do
dono). Revogar uma correção é a ação explícita **Desfazer** — a pastilha da faixa e a tecla
`UNDO_CORRECTION` —, e ela desaparece no primeiro `⌫`, porque depois dele o texto sob o cursor já não
é o que foi corrigido.

O apagar segurado na fase de palavra usa a mesma ordem: com seleção, o tique apaga a seleção e para
por ali; sem seleção, apaga a palavra inteira.

## 7. Acessibilidade do teclado

Uma `View` desenhada com Canvas não expõe nós por padrão. `VistaDoTeclado` registra um
`ExploreByTouchHelper` que publica **um nó virtual por tecla**:

- `contentDescription` = `R.string.key_desc_*` ("Tecla a", "Apagar", "Espaço", "Números e
  símbolos", "Maiúsculas"/"Caps lock ativado", …);
- retângulo em coordenadas do pai (posição real da tecla);
- `ACTION_CLICK` insere a tecla; em teclas com acentos, `ACTION_LONG_CLICK` **abre a janela de
  variantes** (os itens são publicados como nós, então o leitor de tela alcança todas); na barra
  de espaço, `ACTION_LONG_CLICK` troca o idioma;
- alvo mínimo: a menor tecla (vírgula, ~30 × 36 dp) é a da referência; cada tecla recebe ainda
  como área tocável o retângulo desenhado **mais meio vão em cada lado** (34,5 × 43 dp), de modo
  que o vão entre duas teclas pertence a ambas e não existe pixel morto entre teclas.

## 8. Como verificar no aparelho

1. Altura: comparar a captura do aparelho com `ref-teclado-2` sobreposta — a linha de números deve
   cair no mesmo lugar. Com o preset **Compacto** a diferença é a barra de sugestões (30 dp) que a
   captura não tem.
2. Largura: a barra de espaço deve ocupar ~4,45 teclas (nas capturas, ~37 % da largura).
3. Legibilidade: rótulos a ~22 dp (32 px de altura de maiúscula a densidade 2,0) em teclas de
   36 dp, como na referência.
4. Alcançar com o polegar: `?123`, vírgula e espaço com a mão direita; shift com a esquerda.
5. Acentos: toque longo em `a`, `e`, `i`, `o`, `u`, `c` deve abrir a janela com as variantes
   corretas (e maiúsculas quando o shift está ativo).
6. A calibração está travada por teste: `TesteDeGeometriaDoTeclado` (JVM, sem aparelho) refaz a mesma
   aritmética de `MetricasDoTeclado` + `LayoutsDoTeclado` e falha se uma tecla, vão ou margem sair
   dos valores medidos nas capturas.
