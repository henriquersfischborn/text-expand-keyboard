# Design do teclado (calibrado pelas capturas do teclado atual)

Este documento descreve o teclado **como ele foi implementado**, calibrado a partir das três
capturas de tela do teclado que o dono do projeto usava (`ref-teclado-1/2/3`). O critério de
sucesso declarado é: *"o mais parecido possível, principalmente no tamanho e nas posições"*.

## 1. Anatomia vertical

```
┌──────────────────────────────────────────────────────────────┐
│ barra de sugestões            30 dp  (3 chips + ícones)      │
├──────────────────────────────────────────────────────────────┤
│ toolbar de ícones             34 dp  (5 ícones distribuídos) │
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

Altura total nos presets (`KeyboardHeight`); a área das teclas é o preset menos a barra e a
toolbar:

| Preset | Total (dp) | Teclas (dp, 5 linhas) |
|---|---|---|
| **Compacto (padrão)** | **288** | **~36** |
| Pequeno | 310 | ~40 |
| Médio | 332 | ~45 |
| Alto | 356 | ~49 |
| Extra alto | 384 | ~55 |

O preset padrão é o que reproduz as capturas. Medindo `ref-teclado-2` (720 × 1600 px, densidade
2,0 — tela de 360 dp, que é o aparelho do dono): toolbar de 34 dp, margem de 8,75 dp em volta da
grade, linhas de 36,5 dp e vãos de 7 dp entre linhas, o que dá **262 dp de teclado visível**. Como
a barra de sugestões é um requisito deste projeto (nas capturas ela não aparece porque o campo
estava vazio), ela entra acima, com 30 dp: 262 + 30 ≈ **292 dp**, e o preset **Compacto** de 288 dp
é o que chega mais perto disso — 224 dp de área de teclas para as mesmas cinco linhas, ou seja
36 dp por linha contra os 36,5 dp da referência (2 % de diferença).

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

## 4. Toolbar

Cinco ícones com peso igual, na mesma ordem das capturas:

| Posição | Ícone | Ação |
|---|---|---|
| 1 | grade 2×2 | painel de comandos |
| 2 | marca do Expansor (tecla com linhas crescentes) | abre o aplicativo de gestão |
| 3 | engrenagem | configurações |
| 4 | prancheta | área de transferência |
| 5 | microfone | voz (via teclado de voz do sistema) — **só aparece se existir** um teclado de voz instalado |

## 5. Paleta

Tema escuro (o das capturas):

| Token | Cor | Uso |
|---|---|---|
| `surface` | `#1B1B22` | fundo do teclado, barra e toolbar |
| `keyBackground` | `#2E2E38` | teclas de caractere e espaço |
| `keyPressed` | `#3E3E4A` | tecla pressionada |
| `functionKeyBackground` | `#3B3A57` | shift, backspace, `?123`, `1234`, enter |
| `functionKeyPressed` | `#4B4A6C` | idem, pressionada |
| `label` | `#EAEAF0` | letras e símbolos |
| `hintLabel` | `#A9A9B8` | "PT · EN" na barra de espaço |
| `accent` | `#A79BF2` (violeta) | chips de comando/desfazer, destaque |

Tema claro usa a mesma estrutura com `#EDECF3` de fundo, teclas brancas e funções `#D9D6EA`.

Contraste dos rótulos (WCAG): `#EAEAF0` sobre `#2E2E38` ≈ **12,9:1**; `#EAEAF0` sobre `#3B3A57`
≈ **9,8:1**; ambos acima de AAA (7:1). No tema claro, `#1A1922` sobre `#FFFFFF` = 15,3:1.

Sem bordas por padrão: o contraste entre `keyBackground` e `surface` já delimita as teclas, como
nas capturas. A opção "bordas das teclas" existe nas configurações para quem preferir.

## 6. Feedback e tempos

| Evento | Tempo/comportamento |
|---|---|
| Destaque da tecla | imediato (repintura síncrona no toque) |
| Pré-visualização da tecla | aparece no `ACTION_DOWN` |
| Janela de acentos | abre após **380 ms** de toque contínuo |
| Repetição do backspace | começa após **420 ms**, repete a cada **55 ms**, no máximo 200 vezes, e o toque de soltura **não** apaga outro caractere |
| Cancelamento | arrastar ~0,55 × altura da tecla para fora |
| Modo cursor na barra de espaço | ativa ao arrastar **14 dp**; move 1 caractere a cada **9 dp** |
| Idioma (toque longo no espaço) | 380 ms, sem inserir espaço |
| Ponto por toque duplo no espaço | dois toques em sequência, com espaço simples anterior a uma palavra; se o espaço anterior já existe (por exemplo depois de `.`), o segundo toque **não** empilha outro espaço |

## 7. Acessibilidade do teclado

Uma `View` desenhada com Canvas não expõe nós por padrão. `KeyboardView` registra um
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
6. A calibração está travada por teste: `KeyboardGeometryTest` (JVM, sem aparelho) refaz a mesma
   aritmética de `KeyboardMetrics` + `KeyboardLayouts` e falha se uma tecla, vão ou margem sair
   dos valores medidos nas capturas.
