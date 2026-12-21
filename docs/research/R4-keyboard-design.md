# R4 — Especificação visual, de grade e de interação do teclado "Expansor"

**Agente:** R4 (UX/UI do teclado e identidade visual)
**Alvo:** Motorola Moto G47 — Android 15, 1080 × 2400 px, ~6,5", 60–120 Hz
**Densidade assumida:** 404,8 ppi → bucket **420 dpi** → `d = 2,625` → **411,43 dp × 914,29 dp** (a confirmar no aparelho com `adb shell wm density`)
**Este documento é o contrato de implementação.** Toda medida está em `dp` (e em `px` quando útil para conferência em 1080p). Fórmulas usam `dp`; converta com `px = dp * density`.

---

## 0. Premissas e o que é suposição

As três capturas de tela de referência citadas pelo usuário **não estavam disponíveis**. Este documento especifica o layout convencional do Gboard a partir de conhecimento autoritativo e marca explicitamente onde houve escolha.

| # | Suposição | Impacto | Como confirmar |
|---|---|---|---|
| S1 | Colunas da grade = **10 u** (QWERTY, símbolos, número). | Unidade de medida de todas as larguras | Comparar com o Gboard em retrato, 411 dp |
| S2 | Página de símbolos 1 = dígitos na linha 1; `@ # $ % & * - + ( )` na linha 2; linha 3 termina com ⌫. O Gboard pode ter outra distribuição exata na linha 3. | Posição de 7 teclas | Ver no Gboard e ajustar as 7 teclas da linha 3 (o resto está travado) |
| S3 | Página de símbolos 2 começa com `~ \` | • √ π ÷ × ¶ ∆` (convenção Gboard). | Ordem da linha 1 da pág. 2 | idem |
| S4 | Barra de sugestões: 3 sugestões em terços iguais, alinhadas à esquerda. | Largura de cada sugestão | Confirmar alinhamento (esquerda vs. centro) |
| S5 | Altura do teclado padrão (passo 3) = 204 dp de área de teclas. | Altura total = 272 dp (~29,7 % da tela) | Sensação de alcance com o polegar |
| S6 | Teclado numérico ocupa 3 colunas de largura total (padrão Gboard em `inputType=phone`). | Teclas muito largas | Ver no Gboard `type=phone` |
| S7 | Nome de exibição do produto nos ícones/textos: "Expansor". | Textos do app | — |

**Proibições de identidade:** nada de assets, traçados, gradientes, sombras ou proporções do Gboard. Tudo abaixo é desenhado do zero. A conveniência de *posição* das teclas é mantida (memória muscular); a *pintura* é original.

---

## 1. Grade de teclas — especificação exata

### 1.1 Modelo da grade

Toda tela do teclado é uma **lista de linhas**; cada linha é uma **lista de teclas**. Cada tecla tem:

```kotlin
data class KeySpec(
    val label: String,            // glifo desenhado (Curta: 1-2 chars; longa: "ABC")
    val output: KeyOutput,        // Char | KeyCode | Action
    val weight: Float,            // unidade padrão (1.0 = uma tecla de letra)
    val longPress: List<Char> = emptyList(),  // acentos/alternativas (popup)
    val kind: KeyKind             // CHAR | SHIFT | BACKSPACE | ENTER | SPACE |
                                  // MODE_ALPHA | MODE_SYM1 | MODE_SYM2 | EMOJI | ACTION
)
data class RowSpec(
    val keys: List<KeySpec>,
    val rowWeight: Float = 10f,   // soma dos pesos que define a unidade da coluna
    val leadingVoid: Float = 0f   // deslocamento em unidades (linha 2 do QWERTY = 0.5)
)
```

Regras:

- **Coluna de referência `COLS = 10`.** Uma tecla de peso `1.0` ocupa 1/10 da largura útil menos o vão horizontal.
- `weight` pode ser fracionário (1,5 / 1,25); a soma dos pesos de cada linha **deve** ser exatamente `rowWeight` (10,0 nas linhas padrão; 3,0 no numérico).
- Toda tecla tem no máximo **2 caracteres** de rótulo curto; rótulos textuais de função (`ABC`, `?123`) usam fonte menor (ver §2.5).
- Nenhuma tecla de texto tem largura < `1.0 u` (garante o alvo mínimo; ver §2.7).

### 1.2 Alfabético QWERTY (layout `alpha`)

4 linhas; `rowWeight = 10.0` em todas.

**Linha 1** — 10 × 1,0

| # | Rótulo | Saída | Peso | Long-press |
|---|---|---|---|---|
| 1 | q | `q` | 1,0 | — |
| 2 | w | `w` | 1,0 | — |
| 3 | e | `e` | 1,0 | é è ê ë ē ė ę |
| 4 | r | `r` | 1,0 | — |
| 5 | t | `t` | 1,0 | — |
| 6 | y | `y` | 1,0 | — |
| 7 | u | `u` | 1,0 | ú ù û ü ū |
| 8 | i | `i` | 1,0 | í ì î ï ī į |
| 9 | o | `o` | 1,0 | ó ò ô õ ö ø ō |
| 10 | p | `p` | 1,0 | — |

**Linha 2** — 9 × 1,0, `leadingVoid = 0.5`

| # | Rótulo | Saída | Peso | Long-press |
|---|---|---|---|---|
| 1 | a | `a` | 1,0 | á à â ã ä å ā |
| 2 | s | `s` | 1,0 | — |
| 3 | d | `d` | 1,0 | — |
| 4 | f | `f` | 1,0 | — |
| 5 | g | `g` | 1,0 | — |
| 6 | h | `h` | 1,0 | — |
| 7 | j | `j` | 1,0 | — |
| 8 | k | `k` | 1,0 | — |
| 9 | l | `l` | 1,0 | — |

**Linha 3** — 1,5 + 7 × 1,0 + 1,5 = 10,0

| # | Rótulo | Saída | Peso | Long-press |
|---|---|---|---|---|
| 1 | ⇧ (ícone) | `SHIFT` | 1,5 | — |
| 2 | z | `z` | 1,0 | — |
| 3 | x | `x` | 1,0 | — |
| 4 | c | `c` | 1,0 | ç ć č |
| 5 | v | `v` | 1,0 | — |
| 6 | b | `b` | 1,0 | — |
| 7 | n | `n` | 1,0 | ñ ń *(opcional: desligado por padrão em pt-BR)* |
| 8 | m | `m` | 1,0 | — |
| 9 | ⌫ (ícone) | `BACKSPACE` | 1,5 | *(segurar = repetir, §5.7)* |

**Linha 4 (função)** — 1,5 + 1,0 + 5,0 + 1,0 + 1,5 = 10,0

| # | Rótulo | Saída | Peso | Long-press |
|---|---|---|---|---|
| 1 | `?123` | `MODE_SYM1` | 1,5 | — |
| 2 | `,` | `,` | 1,0 | — |
| 3 | `espaço` (vazio) | `SPACE` | 5,0 | menu de idiomas (600 ms) |
| 4 | `.` | `.` | 1,0 | `! ? , ; :` (popup de pontuação rápida) |
| 5 | ⏎ (ícone) + texto | `ENTER` | 1,5 | — |

**Linha 0 (opcional, `numberRow = true`)** — 10 × 1,0, inserida **acima** da linha 1:

| # | 1 | 2 | 3 | 4 | 5 | 6 | 7 | 8 | 9 | 10 |
|---|---|---|---|---|---|---|---|---|---|---|
| Rótulo | 1 | 2 | 3 | 4 | 5 | 6 | 7 | 8 | 9 | 0 |
| Saída | `1` | `2` | `3` | `4` | `5` | `6` | `7` | `8` | `9` | `0` |
| Peso | 1,0 em todas |

> Sem long-press na linha numérica (evita colisão com o popup de acento e mantém o alvo limpo).

### 1.3 Estados do shift

| Estado | Rótulo visual | Próximo caractere | Transição |
|---|---|---|---|
| `OFF` | seta vazada, contorno 1,6 dp, `label_secondary` | minúsculo | toque → `ONCE` |
| `ONCE` | seta preenchida, `accent` | MAIÚSCULO | ao digitar 1 letra → `OFF`; 2º toque em ≤ 300 ms → `LOCKED`; 4 s sem digitar → `OFF` |
| `LOCKED` (caps) | seta preenchida + barra inferior 2 dp, `accent` | MAIÚSCULO | toque → `OFF` |

Com `SHIFT` em `ONCE`/`LOCKED`, **todos** os mapas de acento trocam para maiúsculas (`Á À Â Ã Ä Å Ā` / `É È Ê Ë Ē` / `Í Ì Î Ï Ī` / `Ó Ò Ô Õ Ö Ø Ō` / `Ú Ù Û Ü Ū` / `Ç Ć Č`). Os rótulos das teclas passam a ser as maiúsculas.

### 1.4 Símbolos — página 1 (layout `sym1`)

`rowWeight = 10.0`. Esta página cobre dígitos, pontuação de uso diário e parênteses.

**Linha 1** — 10 × 1,0

| 1 | 2 | 3 | 4 | 5 | 6 | 7 | 8 | 9 | 10 |
|---|---|---|---|---|---|---|---|---|---|
| `1` | `2` | `3` | `4` | `5` | `6` | `7` | `8` | `9` | `0` |
| 1,0 | 1,0 | 1,0 | 1,0 | 1,0 | 1,0 | 1,0 | 1,0 | 1,0 | 1,0 |

**Linha 2** — 10 × 1,0 (todos `CHAR`, sem long-press)

| # | 1 | 2 | 3 | 4 | 5 | 6 | 7 | 8 | 9 | 10 |
|---|---|---|---|---|---|---|---|---|---|---|
| Rótulo | `@` | `#` | `$` | `%` | `&` | `*` | `-` | `+` | `(` | `)` |
| Saída | `@` | `#` | `$` | `%` | `&` | `*` | `-` | `+` | `(` | `)` |

**Linha 3** — 1,5 + 7 × 1,0 + 1,5 = 10,0

| # | Rótulo | Saída | Peso |
|---|---|---|---|
| 1 | `=\<` (glifo "mais símbolos", ver §4.3) | `MODE_SYM2` | 1,5 |
| 2 | `"` | `"` | 1,0 |
| 3 | `'` | `'` | 1,0 |
| 4 | `:` | `:` | 1,0 |
| 5 | `;` | `;` | 1,0 |
| 6 | `!` | `!` | 1,0 |
| 7 | `?` | `?` | 1,0 |
| 8 | `/` | `/` | 1,0 |
| 9 | ⌫ | `BACKSPACE` | 1,5 |

**Linha 4** — 1,5 + 1,0 + 5,0 + 1,0 + 1,5 = 10,0
`ABC` (`MODE_ALPHA`, 1,5) · `,` (1,0) · espaço (5,0) · `.` (1,0) · ⏎ (1,5)

### 1.5 Símbolos — página 2 (layout `sym2`)

**Linha 1** — 10 × 1,0: `~` `` ` `` `|` `•` `√` `π` `÷` `×` `¶` `∆`
**Linha 2** — 10 × 1,0: `£` `¢` `€` `¥` `^` `°` `=` `{` `}` `\`

> `\` fica na 10ª coluna da linha 2 (para não colidir com `\\` em tabelas, está escrito isolado entre crases).

**Linha 3** — 1,5 + 7 × 1,0 + 1,5 = 10,0

| # | Rótulo | Saída | Peso |
|---|---|---|---|
| 1 | `?123` | `MODE_SYM1` | 1,5 |
| 2 | `[` | `[` | 1,0 |
| 3 | `]` | `]` | 1,0 |
| 4 | `<` | `<` | 1,0 |
| 5 | `>` | `>` | 1,0 |
| 6 | `©` | `©` | 1,0 |
| 7 | `®` | `®` | 1,0 |
| 8 | `™` | `™` | 1,0 |
| 9 | ⌫ | `BACKSPACE` | 1,5 |

**Linha 4** — idêntica à página 1.

**Cobertura exigida pelo usuário — conferência:** `@ # $ % * / \ ( ) [ ] { } " ' ÷ × = £ ¢ € ¥ © ® ™ < > ~ & ! ? : ; , . + - ° ^` ✔ (todos presentes entre as duas páginas).

Long-press em símbolos: **desligado** (padrão Gboard). Exceção: o `.` da linha 4 (pontuação rápida), válido nas duas páginas.

### 1.6 Numérico / telefone (layout `numeric`)

3 colunas, `rowWeight = 3.0`, 4 linhas. Teclas de peso 1,0; a largura real é limitada por §2.6.

| Linha | Col. 1 | Col. 2 | Col. 3 |
|---|---|---|---|
| 1 | `1` | `2` | `3` |
| 2 | `4` | `5` | `6` |
| 3 | `7` | `8` | `9` |
| 4 | variável ↓ | `0` | ⌫ (`BACKSPACE`, ícone) |

Coluna 1 da linha 4, por `inputType`:

| `inputType` | Tecla | Saída |
|---|---|---|
| `TYPE_CLASS_PHONE` | `+` | `+` |
| `numberDecimal` | `.` | `.` |
| `number` (inteiro) | `,` | `,` |
| `numberPassword` | *(vazio, tecla inexistente → linha com 2 teclas: `0` peso 1,5 e ⌫ peso 1,5)* | — |

A linha 4 no caso `numberPassword` tem `rowWeight = 3.0` ainda, com `0` de peso 1,5 e ⌫ de peso 1,5.
A barra de sugestões permanece visível, com o ícone da esquerda trocado por `ABC` (`MODE_ALPHA`) — é a única saída para letras.

### 1.7 E-mail / URL (layout parametrizado `alpha` + linha 4 estendida)

A linha 4 é **parametrizada** por `EditorInfo.inputType` (mesma grade `rowWeight = 10.0`):

| Modo | Tecla 1 | Tecla 2 | Tecla 3 | Tecla 4 | Tecla 5 | Tecla 6 | Total |
|---|---|---|---|---|---|---|---|
| Normal | `?123` 1,5 | `,` 1,0 | espaço 5,0 | `.` 1,0 | ⏎ 1,5 | — | 10,0 |
| **E-mail** | `?123` 1,5 | `@` 1,0 | espaço 4,0 | `.` 1,0 | `/` 1,0 | ⏎ 1,5 | 10,0 |
| **URL** | `?123` 1,5 | `:` 1,0 | `/` 1,0 | espaço 3,0 | `.com` 2,0 | ⏎ 1,5 | 10,0 |

Regras do modo e-mail/URL:

- `.com` emite `.com` (4 caracteres) de uma vez e **não** recebe popup de preview.
- Correção automática, sugestões de palavras, dicionário e "espaço duplo → ponto" **desligados**.
- A barra de sugestões vira barra de **domínios**: até 3 chips com os domínios mais usados pelo usuário no aparelho (`@gmail.com`, `@hotmail.com`, `@outlook.com`, `@empresa.com.br`) + um chip do último domínio digitado. Tocar insere o texto do chip. Em URL, os chips são TLDs completos (`.com.br`, `.com`, `.net`, `.org`).
- `.` e `/` têm long-press **vazio** (evita roubar o popup de acentos no meio da digitação de endereço).

### 1.8 Teclas especiais — códigos e rótulos

| `KeyCode` | Ícone | Emite |
|---|---|---|
| `SHIFT` | ⇧ (§4.1) | muda estado |
| `BACKSPACE` | ⌫ (§4.2) | `deleteSurroundingText(1,0)` |
| `ENTER` | ⏎ (§4.4) | `performEditorAction` se `imeOptions.actionId != 0`, senão `sendKeyEvent(KEYCODE_ENTER)` |
| `SPACE` | — | `commitText(" ", 1)` |
| `MODE_ALPHA` | texto `ABC` | layout `alpha` |
| `MODE_SYM1` | texto `?123` | layout `sym1` |
| `MODE_SYM2` | glifo `=\<` | layout `sym2` |
| `EMOJI` | 🙂 (§4.5) | painel emoji |

Rótulo dinâmico do `ENTER` (10 sp, ao lado do ícone, quando a largura ≥ 1,5 u):

| `imeOptions` | Texto |
|---|---|
| `IME_ACTION_SEARCH` | "Buscar" |
| `IME_ACTION_SEND` | "Enviar" |
| `IME_ACTION_GO` | "Ir" |
| `IME_ACTION_DONE` | "Concluir" |
| `IME_ACTION_NEXT` | "Avançar" |
| `IME_ACTION_PREVIOUS` | "Voltar" |
| `IME_NULL` / sem ação | só o ícone |

---

## 2. Métricas

Todas as fórmulas em **dp**, com `d` = densidade (2,625 neste aparelho). A ordem de cálculo é obrigatória.

### 2.1 Constantes

| Símbolo | Valor | Observação |
|---|---|---|
| `W` | largura da janela do IME (dp) | 411,43 dp em retrato |
| `COLS` | 10 | colunas de referência (3 no numérico) |
| `sidePad` | **3 dp** | margem lateral |
| `gapH` | **3 dp** | vão horizontal entre teclas |
| `gapV` | **3 dp** | vão vertical entre linhas |
| `stripH` | **44 dp** | altura da barra de sugestões |
| `rowH` | derivado | altura de cada linha de tecla |
| `nRows` | 4 (5 com linha numérica) | |

### 2.2 Largura de tecla

```kotlin
unit   = (W - 2*sidePad + gapH) / COLS          // largura da coluna (inclui o vão)
keyW(w)= w * unit - gapH                        // largura DESENHADA da tecla de peso w
x(w)   = sidePad + unit * pesoAcumuladoAntes    // borda esquerda
```

Por que `+ gapH`: com essa definição a borda direita da última coluna cai exatamente em `W - sidePad` (simetria perfeita). **Não** use `w*unit` como largura, ou a tecla da direita "come" a margem.

Valores em 1080p (`d = 2,625`):

- `unit = (411,43 - 6 + 3) / 10 = 40,84 dp` → **107,2 px**
- `keyW(1.0) = 37,84 dp` → **99,3 px**
- `keyW(1.5) = 58,27 dp` → **153,0 px**
- `keyW(5.0) = 201,22 dp` → **528,2 px**

Linha com `leadingVoid`: a primeira tecla começa em `sidePad + unit * leadingVoid` e a linha **mantém** `unit` calculado com `COLS = 10` (não recalcule por linha, ou a linha 2 do QWERTY fica torta).

Linha com menos teclas que `COLS` e sem `leadingVoid` (ex.: `numberPassword`): `unit_row = (W - 2*sidePad + gapH) / rowWeight` com `rowWeight` = soma dos pesos da linha.

### 2.3 Altura de linha

```kotlin
rowH = (H_area - (nRows - 1) * gapV) / nRows
```

`H_area` (altura da área de teclas, **sem** a barra de sugestões e **sem** a barra de navegação do sistema).

Os 5 passos de altura (configuração do usuário) definem `baseH`:

| Passo | Nome | `baseH` (dp) | `rowH` @4 linhas | fonte das letras |
|---|---|---|---|---|
| 1 | Compacto | 172 | 40,75 dp / 107,0 px | 19 sp |
| 2 | Baixo | 188 | 44,75 dp / 117,5 px | 21 sp |
| 3 | **Padrão** | **204** | **48,75 dp / 128,0 px** | **22 sp** |
| 4 | Alto | 224 | 53,75 dp / 141,1 px | 25 sp |
| 5 | Máximo | 244 | 58,75 dp / 154,2 px | 26 sp |

```kotlin
H_area = baseH[passo] + (if (numberRow) 47.0f else 0.0f)   // 44 dp de linha + 3 dp de vão
```

A linha numérica **não** comprime as outras: a área cresce 47 dp. Isso mantém `rowH` estável — nenhuma tecla encolhe abaixo do mínimo ao ligar/desligar a linha numérica.

**Altura total da janela do IME:**

```kotlin
H_ime = stripH(44) + H_area + bottomInset   // bottomInset = inset de gestos do sistema (~24 dp)
```

Padrão no Moto G47: `44 + 204 + 24 = 272 dp` = **714 px** = **29,7 %** de 2400 px. (Gboard fica entre 28 % e 30 %.)

### 2.4 Canto e formas

```kotlin
keyRadius = clamp(0.12f * min(keyW, rowH), 3f, 8f)   // dp
```

Padrão: `0.12 * 37,84 = 4,54 dp` → **4,5 dp (11,8 px)**.
Estilos de tecla (configuração do usuário):

| Estilo | `keyRadius` | Borda | Sombra |
|---|---|---|---|
| **Preenchido** (padrão) | fórmula | nenhuma | nenhuma |
| **Contornado** | fórmula | 1 dp `border_strong` | nenhuma |
| **Elevado** | `keyRadius * 0.9` | nenhuma | `elevation` 2 dp, `spotColor` = 8 % `#000000` |

### 2.5 Tipografia

```kotlin
letterSize   = clamp(round(0.46f * rowH), 16, 26)   // sp @fontScale 1.0
funcTextSize = clamp(round(0.28f * rowH), 11, 15)   // "ABC", "?123"
subSize      = round(0.52f * letterSize)            // dica de acento (canto sup. direito)
enterTextSize= round(0.34f * rowH)                  // rótulo dinâmico do Enter
stripTextSize= 16 sp (fixo)
stripHintSize= 13 sp (fixo)
popupTextSize= round(1.35f * letterSize)            // 30 sp no padrão
panelTitle   = 15 sp (medium); panelBody 14 sp; panelCaption 12 sp
```

Pesos: letras/símbolos **Regular 400**; `?123`/`ABC` **Medium 500**; sugestões **Medium 500**; rótulo do acento no popup **Medium 500**.
Fonte: `Typeface.SANS_SERIF` (Roboto do sistema) — não embutir fonte no APK; mantém 3 MB de peso e herda hinting do sistema.
`fontScale` do sistema: multiplicar por `min(fontScale, 1.15)` e **nunca** acima de `rowH * 0.62`, para não estourar a tecla.

### 2.6 Teclado numérico

`numericKeyW` tem teto, senão em 3 colunas as teclas ficam com 136 dp:

```kotlin
numericKeyW = min((W - 2*sidePad - 2*gapH) / 3, 120f)   // dp, teto 120
numericLeft = (W - (3*numericKeyW + 2*gapH)) / 2          // centraliza
numericFont = round(1.15f * letterSize)                   // 25 sp no padrão
numericRadius = clamp(0.10f * min(numericKeyW, rowH), 3f, 10f)
```

No padrão: `numericKeyW = min(133,1 ; 120) = 120 dp` (315 px); `numericLeft = 22,7 dp`; `rowH` = `(204 - 3*3)/4 = 48,75 dp`.

### 2.7 Alvo mínimo de toque (48 dp) — desvio declarado

Em 10 colunas na largura de 411,43 dp, a **largura máxima possível** de uma tecla é `unit - gapH = 37,84 dp`. **48 × 48 dp é geometricamente impossível em QWERTY de 10 colunas** (o Gboard também não cumpre). O que fazemos:

1. **Região de toque sem vão**: cada tecla recebe como área tocável `keyW + gapH` × `rowH + gapV` = **40,84 × 51,75 dp** (107 × 136 px). O vão é dividido ao meio entre as teclas vizinhas; a soma das áreas = área total (nenhum pixel morto).
2. **Extensão vertical**: `top - gapV/2` e `bottom + gapV/2`, garantindo **≥ 48 dp** no eixo vertical em todos os passos (51,75 dp no padrão; 43,75 dp no passo 1 e 47,75 dp no passo 2 — nesses dois passos a área tocável fica ligeiramente abaixo de 48 dp; aceitável e igual ao Gboard).
3. **Teclas de função e todos os painéis** cumprem 48 × 48 dp (largura ≥ 58 dp nas teclas de 1,5 u; células de emoji 48,9 dp; linhas de lista ≥ 56 dp).
4. Item de acento do popup: `≥ 37,84 × 57,5 dp` (mesma regra de vão).

**Registro no documento de QA:** a WCAG 2.5.8 (24 × 24 px CSS) é cumprida com folga; a diretriz Android de 48 dp é cumprida no eixo vertical e **não** no horizontal nas teclas de letra — decisão de produto, medida acima.

### 2.8 Preview (popup) de tecla

```kotlin
popupW = 1.32f * keyW          // 49,95 dp / 131 px
popupH = 1.18f * rowH          // 57,5 dp / 151 px
popupBottomY = keyTop + 0.10f * rowH    // sobrepõe levemente a tecla
popupCenterX = clamp(keyCenter, sidePad + popupW/2, W - sidePad - popupW/2)
popupRadius  = 10 dp; cauda = triângulo de 12×7 dp, centrado em popupCenterX
```

Popup de acento (lista horizontal):

```kotlin
itemW    = 1.0f * popupW        // 49,95 dp
itemH    = popupH
padX     = 6 dp
gapItems = 0 dp (os itens são contíguos; a seleção é uma faixa de destaque com raio 8 dp)
popupAccentW = n*itemW + 2*padX                       // n = nº de acentos
scale = min(1f, (W - 2*sidePad) / popupAccentW)       // encolhe se não couber
```

Com 8 acentos: `8*49,95 + 12 = 411,6 dp` > `405,43 dp` disponíveis → `scale = 0,985` (o popup ocupa 405,4 dp e cada item fica com 49,2 dp). Acima de 8 itens o fator continua caindo; o mínimo aceitável é `scale = 0,80` (item de 40 dp) — acima disso, dividir em duas linhas.

---

## 3. Cores

Formato `#RRGGBB`. Nomes de token a usar no `ColorScheme` do teclado (não confundir com o `MaterialTheme` do app de administração; ver §7).

### 3.1 Paleta primária — "Índigo Expansor"

| Token | Claro | Escuro | Uso |
|---|---|---|---|
| `kb_bg` | `#DDE2EB` | `#0F1218` | fundo da área de teclas |
| `key_bg` | `#FFFFFF` | `#262C38` | tecla de letra/símbolo |
| `key_bg_pressed` | `#C9D2E2` | `#3A4354` | tecla sob o dedo |
| `key_func_bg` | `#CFD6E3` | `#1A1F28` | `?123`, `ABC`, shift, ⌫, ⏎ |
| `accent` | `#3B44C9` | `#A8A2FF` | shift ativo, foco, barra de acento, sublinhado |
| `on_accent` | `#FFFFFF` | `#0F1218` | rótulo sobre `accent` |
| `label` | `#14171D` | `#EEF1F7` | glifos de tecla |
| `label_secondary` | `#4E5668` | `#A9B2C6` | dica de acento, ícones inativos |
| `strip_bg` | `#F6F8FC` | `#191E26` | barra de sugestões |
| `strip_text` | `#1A1E26` | `#E7EBF3` | sugestões |
| `strip_secondary` | `#4E5668` | `#A9B2C6` | ícones da barra e sugestão central desabilitada |
| `popup_bg` | `#3B44C9` | `#A8A2FF` | balão de preview/acento |
| `popup_label` | `#FFFFFF` | `#0F1218` | glifo no balão |
| `disabled` | `#9AA2B1` | `#5B6474` | tecla sem ação (ex.: ⌫ em campo vazio) |
| `border_subtle` | `#B3BDD0` | `#3E4657` | fio decorativo do estilo "Contornado" leve |
| `border_strong` | `#7E8BA3` | `#6E798F` | borda do estilo "Contornado" |

### 3.2 Contrastes calculados (WCAG 2.1, luminância relativa sRGB)

**Tema claro**

| Par | Razão | AA (4,5) |
|---|---|---|
| label / key_bg | **17,95 : 1** | ✔ |
| label / key_bg_pressed | **11,79 : 1** | ✔ |
| label / key_func_bg | **12,29 : 1** | ✔ |
| label / kb_bg | **13,81 : 1** | ✔ |
| label_secondary / key_bg | **7,36 : 1** | ✔ |
| label_secondary / key_func_bg | **5,04 : 1** | ✔ |
| label_secondary / key_bg_pressed | **4,83 : 1** | ✔ |
| label_secondary / kb_bg | **5,66 : 1** | ✔ |
| strip_text / strip_bg | **15,71 : 1** | ✔ |
| strip_secondary / strip_bg | **6,92 : 1** | ✔ |
| on_accent / accent | **7,35 : 1** | ✔ |
| accent / key_bg (ícone) | **7,35 : 1** | ✔ |
| popup_label / popup_bg | **7,35 : 1** | ✔ |
| disabled / key_bg | 2,57 : 1 | isento (1.4.3 exclui elementos desabilitados) |
| border_subtle / key_bg | 1,89 : 1 | decorativo (a tecla se identifica pelo preenchimento) |
| border_strong / key_bg | **3,44 : 1** | ✔ 1.4.11 (não-texto ≥ 3:1) |

**Tema escuro**

| Par | Razão | AA |
|---|---|---|
| label / key_bg | **12,38 : 1** | ✔ |
| label / key_bg_pressed | **8,79 : 1** | ✔ |
| label / key_func_bg | **14,61 : 1** | ✔ |
| label / kb_bg | **16,57 : 1** | ✔ |
| label_secondary / key_bg | **6,58 : 1** | ✔ |
| label_secondary / key_func_bg | **7,77 : 1** | ✔ |
| label_secondary / key_bg_pressed | **4,68 : 1** | ✔ |
| strip_text / strip_bg | **14,00 : 1** | ✔ |
| strip_secondary / strip_bg | **7,86 : 1** | ✔ |
| on_accent / accent | **8,28 : 1** | ✔ |
| accent / key_bg | **6,19 : 1** | ✔ |
| popup_label / popup_bg | **8,28 : 1** | ✔ |
| disabled / key_bg | 2,35 : 1 | isento |
| border_strong / key_bg | **3,20 : 1** | ✔ |

> **Todas as combinações de texto em uso passam AA (≥ 4,5:1), com mínimo de 4,68:1** (label_secondary sobre tecla pressionada no escuro). Os únicos pares abaixo de 4,5 são `disabled` (isento por definição) e `border_subtle` (fio decorativo).

### 3.3 Paleta alternativa — "Âmbar Papel" (segunda identidade, selecionável)

| Token | Claro | Escuro |
|---|---|---|
| `kb_bg` | `#EDE6DB` | `#12100D` |
| `key_bg` | `#FFFDFA` | `#2B2622` |
| `key_bg_pressed` | `#DCD2C1` | `#3A3329` |
| `key_func_bg` | `#E2DACD` | `#1D1915` |
| `accent` | `#A6470F` | `#F0A24B` |
| `on_accent` | `#FFFFFF` | `#17120E` |
| `label` | `#1B1611` | `#F5EFE6` |
| `label_secondary` | `#655A4E` | `#B3A594` |
| `strip_bg` | `#FAF6EF` | `#232019` |
| `strip_text` | `#1B1611` | `#F5EFE6` |
| `popup_bg` | `#A6470F` | `#F0A24B` |
| `popup_label` | `#FFFFFF` | `#17120E` |
| `disabled` | `#A99B8A` | `#6B6157` |

Contrastes medidos: label/key **17,69 : 1** (claro) e **13,09 : 1** (escuro); label/func **12,95** e **15,28**; secondary/key **6,62** e **6,22**; secondary/func **4,84** e **7,26**; on_accent/accent **5,95** e **8,83**; strip_text/strip **16,67** e **14,22**; disabled/key 2,67 e 2,48 (isentos). Tudo AA.

### 3.4 Cor de destaque escolhida pelo usuário

- `accent` é substituível por 8 presets + color picker livre.
- Aplicação de `accent`: fill do shift ativo, barra de seleção do popup, sublinhado de foco, ícone do painel ativo, *badge* do gatilho nos comandos.
- **Regra de segurança automática**: se `contrast(accent, key_bg) < 4,5`, o rótulo sobre accent passa a `on_accent = label` (em vez de branco/preto) e o ícone desenhado sobre `key_bg` usa `accent` escurecido/clareado (LCH lightness ±18) até atingir 4,5:1. Se `contrast(accent, key_bg) < 3,0`, o app **recusa** a cor e avisa "cor com contraste insuficiente".
- `accent` nunca é usado como cor de texto de sugestão; essa função é sempre de `strip_text`.

---

## 4. Iconografia (traçados originais, desenháveis com `Path`)

**Regra geométrica comum:** todos os ícones são desenhados numa caixa de `24 × 24` unidades, escalada para `iconSize = 0.52 * rowH` (25,4 dp no padrão); espessura de traço `stroke ∈ {1,8 dp; 2,0 dp}` com `StrokeCap.ROUND`, `StrokeJoin.ROUND`. Ícones de função usam `label_secondary`; quando ativos, `accent`.

### 4.1 Shift (⇧)

- `OFF`: chevron aberto — `M12,4 L20,13 L16,13 L16,19 L8,19 L8,13 L4,13 Z`, **só contorno**, sem preenchimento.
- `ONCE`: o mesmo polígono **preenchido**.
- `LOCKED`: preenchido + barra `M8,21.5 H16` (traço 1,8).
- Originalidade: vértice superior único e ângulo de 48° (não 60° como setas de sistema), base reta.

### 4.2 Backspace (⌫)

- Contorno de um "escudo de etiqueta": `M9,4 H21 A2,2 0 0 1 23,6 L23,18.4 A2,2 0 0 1 21,20 H9 L2,12 Z`.
- Dentro, um **X** com traços 2,0 dp de `(8,9)` a `(14,15)` e de `(14,9)` a `(8,15)`.
- Sem preenchimento quando inativo; preenchido com 12 % de `label` sob o dedo.

### 4.3 "Mais símbolos" (`=\<`)

- Três elementos: barra `M5,8.5 H13` e barra `M5,15.5 H13` (traço 1,8), e um chevron `M16,8 L21,12 L16,16` (traço 1,8).
- Lê-se como "formatos/mais" sem copiar o `=\<` tipográfico do Gboard.

### 4.4 Enter (⏎)

- Traço em L invertido com seta: `M19,5 V13 A2,2 0 0 1 17,15 H7` + ponta `M10.5,11.5 L7,15 L10.5,18.5`.
- Com ação definida, o traço encolhe 20 % e o rótulo textual entra à direita.

### 4.5 Emoji (🙂)

- Círculo de contorno `r = 8,5` centrado em `(12,12)`, traço 1,8.
- Dois olhos: segmentos verticais de `(8.8,9.8)` a `(8.8,11.2)` e de `(15.2,9.8)` a `(15.2,11.2)` com `StrokeCap.ROUND`.
- Boca: arco de 120° com raio 4,6 centrado em `(12,12.8)`, aberto para baixo.

### 4.6 Barra de comandos (`/`)

- Glifo de **gatilho**: traço `M8,19 L16,5` (a barra) com um paralelepípedo de 4 × 3 dp na ponta inferior direita (`M7,17.5 h4 v3 h-4 z`), sugerindo "atajo → expansão".
- Alternativa: substituir por um `chip` com o texto `/` em 15 sp medium — é o mais legível em 1080p. **Escolher o chip tipográfico** para a barra (ver §6.1) e usar o traçado somente no título do painel.

### 4.7 Ferramentas / chevron (`v` com barra)

- Chevron `M7,9 L12,14 L17,9` (traço 2,0) sobre uma barra curta `M7,19.5 H17` (traço 1,8).
- Comunica "abrir bandeja", não "menu de três pontos".

### 4.8 Área de transferência

- Duas folhas sobrepostas, cantos assimétricos: retângulo de `(7,6)` a `(15,13)` com canto inferior direito cortado em 2 unidades, e retângulo de `(11,9)` a `(19,18)`. Traço 1,8, sem preenchimento.

### 4.9 Microfone

- Cápsula: `M12,3.5 A2.8,3.6 0 0 1 14.8,7.1 V12 A2.8,3.6 0 0 1 9.2,12 V7.1 A2.8,3.6 0 0 1 12,3.5 Z` (contorno).
- Berço: arco `M6.5,11.8 A5.5,5.5 0 0 0 17.5,11.8` (traço 1,8) + haste `M12,17.3 V20`.

### 4.10 Engrenagem (configurações)

- Círculo externo octogonal de raio 8 com 6 dentes retangulares de 2,4 × 2 dp, e furo central de raio 3,1. Traço 1,8.
- Para não parecer Material: dentes em número par (6) e furo **hexagonal** em vez de circular.

### 4.11 Globo / idioma

- Círculo de raio 8,5 + meridiano vertical (elipse de eixos 7,5 × 17) + paralelo horizontal `M3.8,12 H20.2`. Traço 1,8.

### 4.12 Uma mão

- Ícone de uma "tela deslocada": retângulo de `(4,4)` a `(20,20)` com raio 2,5; dentro, um retângulo menor deslocado à direita (de `(10,9)` a `(17,17)`), e uma seta `M5,20 L9,16` com ponta. Traço 1,8.

### 4.13 Desfazer

- Seta circular: arco de 240° de raio 6,5 centrado em `(12.5,12.5)` com ponta `M6.2,13 L9.4,9.8 L12.2,13.2`. Traço 2,0.

### 4.14 Espaço e vírgula/ponto

- `espaço`: **sem ícone**, tecla vazia (padrão Gboard). Durante a rolagem de cursor, desenha-se `◀ ▮ ▶` (§5.6).
- `,` e `.`: glifos tipográficos do sistema em `letterSize`, não ícones vetoriais.

### 4.15 Ícone do painel de variáveis

- Chave de formulário: `M4,8 H20 V20 H4 Z` com raio 2 + duas linhas de preenchimento horizontais (2 dp de altura) em `y = 12` e `y = 16`, e um cursor vertical em `x = 9`.

---

## 5. Comportamento e interação

### 5.1 Aparência e destaques

| Evento | Tempo | Detalhe |
|---|---|---|
| Destaque de pressão | **imediato no `ACTION_DOWN`** (≤ 16 ms @60 Hz, ≤ 8,3 ms @120 Hz) | pintura de `key_bg_pressed`; **sem** animação de escala |
| Popup de preview | **50 ms** após o `DOWN` | só para teclas `CHAR` com preview ligado |
| Fim do destaque | no `UP`/`CANCEL` do ponteiro | transição de cor instantânea; nenhum fade |
| Popup de acento | **400 ms** | fecha com 80 ms de fade |

Nunca animar a geometria da tecla: a sensação de teclado físico vem da ausência de movimento. Só cor e popup.

### 5.2 Cancelamento por arrasto

- A tecla cancela quando o ponteiro sai do retângulo da tecla **expandido em 12 dp em todas as direções**.
- **Exceção:** deslocamento para **cima** nunca cancela enquanto o popup de acento estiver aberto (é a zona de arrasto dos acentos).
- Arrastar para baixo além de `1,0 * rowH` cancela e não emite nada.
- Cancelamento não emite som nem háptico.

### 5.3 Acentos por long-press (com seleção por arrasto)

1. `DOWN` → agenda o timer de **400 ms**.
2. Timer dispara: háptico de gatilho + popup abre acima da tecla (lista na ordem declarada em §1.2/1.3).
3. Arrastar horizontal: o item sob o dedo (faixa `±itemW/2` do centro) fica com fundo `accent` a 24 % de alfa e texto `on_accent`; cada troca emite tick háptico de 5 ms. Se o dedo sai do popup em x, o último item continua selecionado (não perde a seleção ao tremer).
4. `UP`: emite o caractere do item selecionado (não fecha com seleção vazia: o 1º item é o próprio caractere base).
5. Cancelar sem emitir: arrastar **para baixo** > `1,2 * rowH` do popup.
6. Long-press **sem** alternativas: dispara somente o háptico de gatilho; nada acontece (sem feedback de erro).

### 5.4 Espaço duplo → ponto

- Duas subidas do espaço com intervalo **≤ 300 ms** emitem `. ` (ponto + espaço) no lugar do 2º espaço. O 1º espaço é mantido.
- Não se aplica em modo e-mail/URL nem em `TYPE_NULL` sem sugestões.

### 5.5 Shift duplo → caps lock

- Dois `UP` do shift em **≤ 300 ms** → `LOCKED`.
- Texto visual de estado e `stateDescription` de acessibilidade atualizados (§8).

### 5.6 Barra de espaço: rolar para mover o cursor

- Ativa com **long-press de 300 ms na barra de espaço** (ou imediatamente se o dedo já se deslocou > `0,35 * keyW` estando na barra e houver movimento horizontal contínuo > 40 dp).
- Sensibilidade: **1 caractere por `0,55 * keyW`** de deslocamento horizontal (≈ 20,8 dp / 55 px).
- Zona morta inicial de 8 dp; cancelamento se `|dy| > 1,25 * rowH`.
- **Afordância visual:** o rótulo da barra desaparece e a tecla passa a mostrar `◀  ▮  ▶` (chevrons a 6 dp das bordas, barra central de 2 × 10 dp em `accent`); acima da tecla aparece um *badge* de 120 × 34 dp com o contexto: os até 5 caracteres em volta do cursor, com o cursor (`|`) em `accent` e os demais em `strip_text`. Ex.: `mu|ndo`.
- Háptico: tick de 5 ms no início e a cada 3 caracteres movidos, e no fim.
- Ao soltar: **não** emite espaço. Se nenhum movimento ocorreu (só o long-press), o espaço é emitido normalmente no `UP`.

### 5.7 Backspace com repetição

| Fase | Tempo |
|---|---|
| `DOWN` | apaga 1 caractere, háptico normal |
| Espera inicial | **400 ms** |
| Repetição | a cada **50 ms** |
| Háptico na repetição | só no 1º tick da repetição; depois silencioso (evita zumbido) |
| Aceleração | após 2 s, intervalo cai para **35 ms** |
| Cancelamento | arrastar para longe ou `CANCEL` para a repetição imediatamente |

### 5.8 Toque no espaço em campo vazio / ⌫ sem texto

Se `getCurrentInputConnection().getExtractedText()` indicar cursor na posição 0 e sem seleção, ⌫ é desenhado em `disabled` e não dispara nada (nem háptico).

### 5.9 Hápticos — pontos exatos

| # | Evento | Efeito |
|---|---|---|
| H1 | `DOWN` em qualquer tecla | 8 ms, amplitude 70 (`HapticFeedbackConstants.KEYBOARD_TAP` como equivalência) |
| H2 | Gatilho do long-press (acento / espaço-cursor) | 10 ms, amplitude 90 |
| H3 | Troca de item no popup de acento | 5 ms, amplitude 50 |
| H4 | Rolagem de cursor: início, cada 3 chars, fim | 5 ms, amplitude 50 |
| H5 | 1ª repetição do ⌫ | 5 ms, amplitude 50 |
| H6 | Abrir/fechar painel, trocar aba | 6 ms, amplitude 60 |
| H7 | Erro/limite (ex.: caps já lockado no nível máximo) | nenhum |

Usar `VibratorManager.defaultVibrator` + `VibrationEffect.createOneShot` com `HapticFeedbackConstants` como fallback. Respeitar o toggle "Vibração" e o modo silencioso do sistema (`AudioManager.getRingerMode()`); em silencioso, H1–H6 viram 0.

### 5.10 Sons — pontos exatos

| # | Evento | Efeito |
|---|---|---|
| S1 | Emissão de caractere (no `UP`) | `FX_KEYPRESS_STANDARD` |
| S2 | Espaço | `FX_KEYPRESS_SPACEBAR` |
| S3 | Enter | `FX_KEYPRESS_RETURN` |
| S4 | ⌫ e repetições | `FX_KEYPRESS_DELETE` |
| S5 | Escolha de acento | `FX_KEYPRESS_STANDARD` |
| S6 | Sugestão aceita | `FX_KEYPRESS_SPACEBAR` (sutil, distinto) |
| — | Popup abrir/fechar, painel, erro | **sem som** |

Usar `AudioManager.playSoundEffect` (obedece ao volume de "efeitos do sistema") e o toggle "Som das teclas". Nunca carregar `SoundPool` próprio.

### 5.11 Multi-touch: nenhum caractere perdido

**Modelo obrigatório: um estado por ponteiro, sem "tecla atual" global.**

```kotlin
data class PointerState(
    val id: Int,
    val keySnapshot: KeySpec,   // capturada no DOWN, IMUTÁVEL
    val keyRect: RectF,
    val shiftAtDown: ShiftState,
    var previewShown: Boolean = false,
    var longPressFired: Boolean = false,
    var accentIndex: Int = -1,
    var moved: Boolean = false
)
val pointers = SparseArray<PointerState>()
val primaryId = // primeiro ponteiro vivo (menor id)
```

Regras:

1. **`ACTION_DOWN` / `ACTION_POINTER_DOWN`**: cria `PointerState` com **cópia** da `KeySpec` resolvida naquele instante (inclusive o estado do shift). Marca a tecla como pressionada (pode haver várias ao mesmo tempo). Só o ponteiro **primário** agenda preview e long-press.
2. **`ACTION_MOVE`**: atualiza cada ponteiro pelo seu `id` (usar `getPointerId(i)` / `findPointerIndex(id)`, nunca o índice bruto). Aplicar cancelamento por ponteiro.
3. **`ACTION_POINTER_UP` / `ACTION_UP`**: **emite o caractere do snapshot** — nunca re-resolve a coordenada do `UP`. É esta regra que elimina a perda de caracteres na digitação rápida (o layout pode mudar entre o `DOWN` e o `UP` de um ponteiro por causa de outro ponteiro).
4. **Ordem de emissão = ordem das subidas.** Se dois dedos descem em `t` e `t+20 ms` e sobem em ordem invertida, o texto sai na ordem de subida. Rejeitamos explicitamente a fila por `DOWN`: ela reordena e produz texto errado em digitação bimanual.
5. **A troca de shift é aplicada no `DOWN`** (não no `UP`): o `shiftAtDown` do snapshot decide a caixa. Assim `shift` + `a` com o shift solto antes do `a` ainda sai `A`.
6. **Não** bloquear novos `POINTER_DOWN` enquanto houver tecla pressionada. Nenhuma variável `currentKey` pode existir.
7. **`ACTION_CANCEL`** (chegada de outra janela, gesto do sistema): limpa `pointers`, não emite nada, para todos os timers.
8. Limite de ponteiros rastreados: 10 (`MotionEvent.getPointerCount()` máx.). Ponteiros extras são ignorados silenciosamente.
9. Se o teclado mudar de layout no meio (ex.: um dedo em `?123` e outro em `a`), o `a` emite `a` mesmo que o layout já seja `sym1` — consequência direta da regra 3.
10. `postInvalidateOnAnimation()` só nas teclas afetadas; nunca `invalidate()` global por movimento.

**Procedimento de teste (obrigatório no QA):** `input` de toque sintético com jitter de 8 ms entre `DOWN`s alternados e rolagem de 3 dedos; comparar a contagem de caracteres emitidos com a do Gboard usando o mesmo script. Meta: **100 % de igualdade**.

### 5.12 Latência e jank

- `onDraw` deve desenhar as ~40 teclas em **< 4 ms** em um Moto G47 (60 Hz). Pré-computar: `Path` de fundo por tecla, `Layout` de texto (cache `StaticLayout`/`measuredText`) e as posições uma única vez por mudança de tamanho/layout.
- Nenhuma alocação dentro de `onDraw` (usar `Paint` reutilizável, `RectF` reciclável, cache de `Path` por raio).
- `requestDisallowInterceptTouchEvent(true)` na janela do IME.

---

## 6. Painéis (emoji, comandos, área de transferência, formulário de variáveis)

### 6.1 Troca entre "teclas" e "painel"

- Contêiner `FrameLayout` de **altura fixa `H_area`**, com dois filhos: `KeySurfaceView` (Canvas) e `PanelHost` (RecyclerView + header). A barra de sugestões **fica sempre** no topo e não muda de altura.
- Troca por `visibility` + cross-fade de **120 ms**; **nenhuma mudança de altura da janela do IME**. A altura constante evita reflow do app hospedeiro (o bug clássico de "a tela pula" ao abrir emoji).
- Um painel só usa `H_area`; conteúdo maior que isso **rola dentro** do painel. A única exceção é o formulário de variáveis, que rola e mantém o botão de ação fixo no rodapé do painel.
- O ícone `/` da barra de sugestões (esquerda) abre **Comandos**; o ícone de ferramentas (direita) abre uma **bandeja** de 4 opções: Emoji, Área de transferência, Uma mão, Configurações. Tocar de novo no ícone do painel ativo volta para `alpha`.
- A tecla `?123`/`ABC` **substitui** o painel pela grade correspondente (mesma altura, mesma barra).
- `EMOJI` no painel: a tecla de ⌫ flutua no canto inferior direito (48 × 48 dp, `key_func_bg` a 90 % de alfa).

**Estrutura comum dos painéis:**

```kotlin
panelHeaderH = 40 dp      // título 15 sp + ações
panelBodyH   = H_area - panelHeaderH     // 164 dp no passo padrão
panelBottomH = 0 dp       // rodapé só no formulário (44 dp, descontado do corpo)
```

### 6.2 Emoji

- Cabeçalho (40 dp): 8 chips de categoria roláveis horizontalmente (Recentes, Carinhas, Gestos, Animais, Comida, Lugares, Objetos, Símbolos). Chip ativo = pílula `accent` a 16 % + texto `accent` 13 sp; inativo = `strip_secondary`.
- Corpo: grade de **8 colunas**; `emojiUnit = (W - 2*sidePad + 2)/8 = 50,93 dp`; célula **48,93 × 48,93 dp** (cumpre 48 dp). Glifo a **30 sp** (0,62 da célula).
- `bodyRows = floor(panelBodyH / 48,93) = 3` linhas visíveis; rolagem vertical com *fling* (velocidade máx. 1200 dp/s, atrito 0,92 por quadro).
- Aba "Recentes": 24 últimos, sem ordenação por slot.
- Toque = insere o emoji via `commitText`; háptico H1; som S1. Long-press emoji = preview grande (2,2 × célula) acima do dedo; ao soltar, insere (padrão Gboard).

### 6.3 Comandos

- Cabeçalho (40 dp): título "Comandos" + ação textual "Novo".
- Corpo: lista com **linha de 56 dp**: badge `/` de 28 × 28 dp (raio 8, `accent` a 14 %, glifo 15 sp), gatilho em 15 sp medium (`strip_text`), prévia da expansão em 13 sp (`strip_secondary`), 1 linha com reticências; chevron de 16 dp à direita.
- Ordenação: mais usados primeiro; busca por toque no título (a lista filtra enquanto o campo de filtro expande em 40 dp no lugar do título, sem mudar a altura total).
- Tocar em comando **sem variáveis** expande imediatamente e fecha o painel. Com variáveis, abre §6.5 **no lugar** da lista.
- Estado vazio: ícone de gatilho a 40 % de alfa, texto "Nenhum comando ainda" + botão "Criar o primeiro".

### 6.4 Área de transferência

- Cabeçalho (40 dp): "Área de transferência" + ação "Limpar" (com `AlertDialog` de confirmação).
- Linhas de **64 dp**: cartão (`key_bg`, raio 10) com 2 linhas de texto (14 sp, máx. 2 linhas com reticências) e rodapé de 12 sp: hora relativa + ícone de fixar de 16 dp à direita.
- Toque = cola (`commitText`); fixar = `long-press`; excluir = arrastar para o lado com fundo `#C62828` a 20 %.
- Rolagem vertical; máximo 20 itens (os não fixados mais antigos caem).
- Estado vazio: "Nada copiado ainda".

### 6.5 Formulário de variáveis

- Cabeçalho (40 dp): título = gatilho do comando (`/bomdia`) + fechar.
- Corpo (rolável): para cada variável declarada, rótulo 13 sp (`strip_secondary`) + campo de 44 dp (fundo `key_bg`, raio 8, texto 15 sp, cursor a 2 dp em `accent`); tipo "data" abre um seletor inline; tipo "opções" vira uma fileira de chips de 36 dp.
- Rodapé fixo (44 dp): botão "Inserir" (preenchido, `accent`, raio 8, 15 sp medium) ocupando 60 % e "Cancelar" texto 40 %; nunca os dois com peso igual.
- Erro de validação: borda de 1,5 dp em `#C62828` + texto 12 sp abaixo do campo; o botão "Inserir" não é desabilitado (evita becos sem saída), ele foca o campo inválido.

### 6.6 Uma mão (modo, não painel)

- Ativado pela bandeja de ferramentas. A área de teclas (grade, não painel) desloca-se horizontalmente em `0,18 * W` (esquerda ou direita, escolhido por um toggle de 2 segmentos) e a largura útil passa a `0,82 * W`; a altura **não** muda.
- Alça de retorno: tecla circular de 40 dp no canto oposto, `key_func_bg`, com o ícone §4.12.

---

## 7. App de administração — direção visual (Material 3)

Base: `MaterialTheme` com `ColorScheme` derivado das **mesmas duas paletas** do §3 (a paleta do teclado e a paleta do app compartilham tokens; o app usa `primary` = `accent` da paleta escolhida). Forma: `Shapes(small = 8, medium = 12, large = 16)`. Tipografia: Roboto com a escala M3 padrão (`headlineSmall` 24 sp, `titleMedium` 16 sp, `bodyMedium` 14 sp, `labelLarge` 14 sp). Sem sombras; hierarquia por cor de superfície tonal (`surface`, `surfaceContainerLow/High`).

**1) Onboarding (3 páginas, sem login)**
Fundo `surface`; 38 % superiores reservados a uma ilustração vetorial original (a grade de teclas em miniatura, o teclado se formando), depois `headlineSmall` de 2 linhas, `bodyMedium` de 3 linhas, indicador de 3 pontos (ativo = `primary`, 8 dp de diâmetro; inativo 6 dp, `outlineVariant`). Rodapé: `FilledButton` de largura total (56 dp) "Continuar" na página 3 vira "Ativar teclado" e, ao lado, `TextButton` "Pular". A página 1 termina com um cartão `surfaceContainerHigh` explicando que o app **não** usa serviços de acessibilidade.

**2) Lista de comandos**
`TopAppBar` centralizada com título "Comandos" e ação `IconButton` de busca; abaixo, uma `SearchBar` M3 colapsada (56 dp) que expande em tela cheia ao tocar. `LazyColumn` com `item` de cartão `surfaceContainerLow` (raio 12, padding 16), duas linhas: gatilho `/bomdia` em `titleMedium` com badge `primary`, e a prévia da expansão em `bodyMedium` `onSurfaceVariant` truncada. Canto direito do cartão: contagem de usos em `labelSmall`. `ExtendedFloatingActionButton` "Novo comando" fixo no canto inferior direito, acima da `NavigationBar` de 3 destinos (Comandos, Ajustes, Ajuda) — **sem** `Drawer`. Swipe para excluir com `SwipeToDismissBox` e `AlertDialog` de confirmação.

**3) Editor de comando**
`TopAppBar` com "Voltar" à esquerda, título "Novo comando"/"Editar" e `TextButton` "Salvar" à direita; estado "alterações não salvas" desabilita o voltar e abre diálogo. Corpo em `Column` rolável: campo Gatilho com prefixo `/` fixo em `onSurfaceVariant` e contador de 32 caracteres; campo Expansão como `OutlinedTextField` multilinha (minLines 4, maxLines 8) com contador; seção "Variáveis" com `AssistChip` por variável e um chip "+" que abre `ModalBottomSheet` (nome, tipo, valor padrão); seção "Classificação" com `FilterChip` de categoria; rodapé fixo com `FilledTonalButton` "Testar no teclado". Validação inline por `supportingText` em `error`; nunca desabilitar o "Salvar".

**4) Ajustes**
`TopAppBar` centralizada "Ajustes" + `NavigationBar` no rodapé. Corpo em seções `ListItem`s de 72 dp separadas por `HorizontalDivider`: **Aparência** (Tema com `SingleChoiceSegmentedButtonRow` Sistema/Claro/Escuro), **Cor de destaque** (linha de 8 círculos de 40 dp com anel de seleção de 2 dp + um "+" para cor livre; feedback textual imediato de contraste), **Altura do teclado** (`Slider` de 5 passos com rótulos e miniatura ao vivo de 120 × 180 dp mostrando a proporção real), **Estilo das teclas** (3 cartões de 96 dp com prévia desenhada: Preenchido/Contornado/Elevado), **Feedback** (3 `Switch`es: Vibração, Som, Prévia ao tocar), **Digitação** (Sugestões, Correção automática, Linha numérica, Duplo espaço → ponto), e por último um `OutlinedButton` "Testar teclado" que abre um campo de texto dentro do app com o IME real.

**Coerência:** o preview de altura e o de estilo usam **o mesmo renderer** do teclado (`KeySurfaceView` em modo preview, escala 0,4), então o que o usuário vê no ajuste é exatamente o que ele digita.

---

## 8. Acessibilidade (teclado desenhado em Canvas)

### 8.1 Modelo

`KeySurfaceView` estende `View` e implementa `ExploreByTouchHelper` (`androidx.customview.widget.ExploreByTouchHelper`), substituindo `dispatchHoverEvent` e `onTouchEvent` com `AccessibilityDelegate`:

```kotlin
override fun getVirtualViewAt(x: Float, y: Float): Int = hitTest(x, y)   // -1 se fora
override fun getVisibleVirtualViews(ids: MutableList<Int>)
override fun onPopulateNodeForVirtualView(id: Int, node: AccessibilityNodeInfoCompat)
```

- **Um nó por tecla**, id = `keyIndex` (0..n) — estável durante o layout, recalculado quando o layout muda (`invalidateRoot()` + evento `TYPE_WINDOW_CONTENT_CHANGED`).
- Popup de acento: nós com id `1000 + index` enquanto o popup estiver aberto.
- Nó da sugestão: id `2000 + index`.
- `node.setBoundsInParent(keyRectExpandido)` — o mesmo retângulo tocável sem vãos do §2.7.
- `className = "android.widget.Button"`; `isClickable = true`; `isLongClickable = alternativas.isNotEmpty()`; `isFocusable = true`; `isEnabled` conforme `disabled`.

### 8.2 Strings `contentDescription` (exatas, pt-BR)

| Tipo de tecla | `contentDescription` |
|---|---|
| Letra minúscula | `"Letra a"` |
| Letra com shift `ONCE` | `"Letra A maiúscula"` |
| Letra com `LOCKED` | `"Letra A maiúscula, caps lock ativado"` |
| `1`…`9`, `0` | `"Número um"` … `"Número zero"` |
| `@` | `"Arroba"` |
| `#` | `"Cerquilha"` |
| `$` | `"Cifrão"` |
| `%` | `"Porcentagem"` |
| `&` | `"E comercial"` |
| `*` | `"Asterisco"` |
| `-` | `"Hífen"` |
| `+` | `"Mais"` |
| `(` | `"Abre parêntese"` |
| `)` | `"Fecha parêntese"` |
| `[` | `"Abre colchete"` |
| `]` | `"Fecha colchete"` |
| `{` | `"Abre chave"` |
| `}` | `"Fecha chave"` |
| `/` | `"Barra"` |
| `\` | `"Barra invertida"` |
| `"` | `"Aspas duplas"` |
| `'` | `"Apóstrofo"` |
| `:` | `"Dois pontos"` |
| `;` | `"Ponto e vírgula"` |
| `!` | `"Exclamação"` |
| `?` | `"Interrogação"` |
| `=` | `"Igual"` |
| `<` `>` | `"Menor que"` / `"Maior que"` |
| `~` | `"Til"` |
| `` ` `` | `"Acento grave"` |
| `^` | `"Circunflexo"` |
| barra vertical (pág. 2) | `"Barra vertical"` |
| `•` | `"Marcador"` |
| `√` | `"Raiz quadrada"` |
| `π` | `"Pi"` |
| `÷` `×` | `"Dividido por"` / `"Multiplicado por"` |
| `¶` `∆` | `"Parágrafo"` / `"Delta"` |
| `£ ¢ € ¥` | `"Libra"` / `"Centavo"` / `"Euro"` / `"Iene"` |
| `°` | `"Grau"` |
| `© ® ™` | `"Copyright"` / `"Marca registrada"` / `"Trade mark"` |
| `,` `.` | `"Vírgula"` / `"Ponto"` |
| shift | `"Maiúscula"` |
| shift `ONCE` | `"Maiúscula ativada"` |
| shift `LOCKED` | `"Caps lock ativado"` |
| `?123` | `"Símbolos"` |
| `ABC` | `"Letras"` |
| `=\<` | `"Mais símbolos"` |
| ⌫ | `"Apagar"` |
| ⏎ | `"Enter"` / dinâmico: `"Buscar"`, `"Enviar"`, `"Ir"`, `"Concluir"`, `"Avançar"`, `"Voltar"` |
| espaço | `"Espaço"` |
| emoji | `"Emoji"` |
| `/` (barra de comandos) | `"Comandos"` |
| ferramentas | `"Ferramentas do teclado"` |
| sugestão | `"Sugestão: casa"` (id 2000+i) |
| item de acento | `"A com acento agudo"` (usar o nome do caractere: `"A com circunflexo"`, `"C cedilha"`…) |

`stateDescription`: `"inativo"` / `"ativo"` / `"caps lock ativado"` no shift; `"vazio"` na barra de sugestões.

### 8.3 Ações

```kotlin
node.addAction(AccessibilityActionCompat(
    AccessibilityNodeInfoCompat.ACTION_CLICK, "Digitar ${nomeAmigavel}"))
node.addAction(AccessibilityActionCompat(
    AccessibilityNodeInfoCompat.ACTION_LONG_CLICK, "Escolher acento"))
```

- `ACTION_CLICK` = digita a tecla (o `performAction` chama a mesma função de commit do toque, **sem** passar pelo `onTouchEvent`).
- `ACTION_LONG_CLICK` = abre o popup de acento e o anuncia (`TYPE_ANNOUNCEMENT`: `"Acentos: agudo, circunflexo, til, trema"`); tocar num item de acento emite `TYPE_VIEW_CLICKED` e o texto.
- `ACTION_ACCESSIBILITY_FOCUS` no espaço com long-press: expor `ACTION_CLICK` apenas (não esconder a repetição de ⌫).
- Teclas de alternância (shift, `?123` não é toggle) expõem `isCheckable = true` / `isChecked` para o shift.

### 8.4 Requisitos gerais

- Ordem de foco = ordem visual (linha a linha, esquerda→direita).
- Nunca depender só de cor para estado: o caps lock tem a barra inferior (§4.1) **e** `stateDescription`.
- `TalkBack` não é um `AccessibilityService` do app: o projeto continua sem serviço de acessibilidade próprio (regra do projeto); o modelo aqui existe **para usuários de TalkBack**, que é um serviço do sistema. A expansão de texto **não** depende dele.
- Alvos: os mesmos retângulos do §2.7 (o `ExploreByTouchHelper` usa exatamente esses bounds).
- Suportar `fontScale` até 1,3 no app de administração (não no teclado, onde a fonte é limitada por `rowH`).
- Testar com TalkBack + "Mostrar áreas tocáveis".

---

## 9. Checklist "verificar no aparelho" (Moto G47, 1080 × 2400)

**Geometria e legibilidade**

- [ ] `adb shell wm size`/`wm density` confirmam 1080 × 2400 e densidade 420 → `d = 2,625`. Se a densidade for diferente, todas as fórmulas continuam válidas em dp; conferir só a conversão px.
- [ ] `rowH` no passo 3 mede **128 px** (49 dp) e `keyW` mede **99 px** (37,8 dp) com uma régua de layout de debug (overlay ligado por `BuildConfig.DEBUG`).
- [ ] Área tocável sem vãos: tocar exatamente na divisa entre duas teclas sempre acerta uma (nunca "nada").
- [ ] Nenhuma tecla de letra com largura < 37 dp em nenhum dos 5 passos.
- [ ] Teclas de função (`?123`, ⌫, ⏎, shift) medem ≥ 58 × 48 dp.
- [ ] Glifos de `m`, `w`, `@`, `%`, `&` sem corte nem sobreposição em `letterSize` 19→26 sp.
- [ ] Acento de `ã õ ç Ç Á` centralizado (usar `Paint.getTextBounds` com o glifo base, não com o acentuado, para não "pular" a linha de base).
- [ ] Tema claro e escuro nos dois presets: nenhum texto com contraste visual pior que o de §3.2 (conferir com o "Contrast Checker" do Android Studio ou um medidor de tela).

**Toque e alcance**

- [ ] Com uma mão, o polegar direito alcança `p`, `l`, ⌫ e ⏎ sem trocar de apoio; o esquerdo alcança `q`, `a`, `z` e `?123`.
- [ ] Altura total de 714 px não cobre o campo de texto do app (abrir Gmail, Chrome e WhatsApp e conferir).
- [ ] No passo 5 (244 dp + 44 + 24 = 312 dp / 819 px) o campo de texto ainda fica visível em paisagem? (Paisagem: usar passo efetivo reduzido em 1 e strip de 40 dp — medir.)
- [ ] Barra de gestos do sistema não intercepta o `⏎` nem a última linha (usar `WindowInsets` e `bottomInset` real).

**Comportamento**

- [ ] Digitar > 200 caracteres rápido, com dois polegares alternando, e comparar com o Gboard o mesmo texto: contagem idêntica, nenhuma troca de letra (repetir 5×).
- [ ] Segurar ⌫ e conferir: 1º apagar imediato, 2º após 400 ms, depois a cada 50 ms.
- [ ] Long-press em `a`: popup em ~400 ms; arrastar até `ã` sem soltar e conferir a emissão.
- [ ] Duplo toque no espaço em ≤ 300 ms gera `. `; com 400 ms de intervalo não gera.
- [ ] Duplo toque no shift vira caps lock; digitar 3 letras continua maiúsculo.
- [ ] Long-press no espaço + arrastar move o cursor e **não** digita espaço; o badge mostra o contexto correto em Gmail, Chrome e WhatsApp.
- [ ] Popup de preview aparece em ~50 ms (medir com `Choreographer` em log de debug) e não "pisca" ao digitar rápido.
- [ ] Painel de emoji abre **sem** mudar a altura da janela: o app por trás não se reposiciona (testar no Chrome com barra de URL).
- [ ] Háptico e som desligáveis de forma independente; em modo silencioso não há vibração.
- [ ] Rotação e `multi-window`: métricas recalculadas, sem tecla cortada.

**Acessibilidade**

- [ ] TalkBack anuncia cada tecla com a string da §8.2, na ordem correta, e `ACTION_LONG_CLICK` abre os acentos.
- [ ] "Mostrar áreas tocáveis" desenha retângulos que cobrem a tela inteira do teclado sem sobreposição.
- [ ] Sugestões são anunciadas ao mudar (`TYPE_WINDOW_CONTENT_CHANGED`), sem inundar o leitor.
- [ ] O app de administração é navegável com TalkBack e fonte a 130 %.

**Desempenho**

- [ ] `gfxinfo` do teclado: 0 frames perdidos durante digitação rápida por 30 s; `onDraw` < 4 ms (Systrace).
- [ ] Memória: sem alocação por quadro (Monitors + Allocation Tracker em 10 s de digitação).
- [ ] Abrir/fechar o painel de emoji 20×: nenhum jank e nenhum reflow do app hospedeiro.

---

## Anexo A — Ordem de desenho de uma tecla (`onDraw`)

1. `key_bg` (ou `key_func_bg`, ou `accent` se shift ativo) com `keyRadius`.
2. Borda, se estilo "Contornado".
3. Glifo: se `CHAR`, texto centralizado com `Paint.textAlign = CENTER` e `y` corrigido por `(ascent + descent)/2`; se `KeyCode` com ícone, `Path` escalado em `iconSize` centrado.
4. Dica de acento (se houver): glifo do **primeiro** acento em `subSize`, `label_secondary`, no canto superior direito com 3 dp de margem — só quando o popup estiver desligado por configuração (evita ruído visual; padrão = **ligado**, porque ajuda o iniciante e não custa aprendizado).
5. Estado pressionado: pintura de `key_bg_pressed` por cima, sem mover nada.
6. Indicador de foco de acessibilidade: contorno de 2 dp `accent` com 2 dp de folga.

## Anexo B — Estrutura de dados de um layout (exemplo `sym1`)

```kotlin
val sym1 = Layout(
  id = "sym1",
  rowWeight = 10f,
  rows = listOf(
    Row(listOf("1","2","3","4","5","6","7","8","9","0").map { KeySpec(it, it.first(), 1f) }),
    Row(listOf("@","#","$","%","&","*","-","+","(",")").map { KeySpec(it, it.first(), 1f) }),
    Row(listOf(
      KeySpec("=\\<", KeyAction.MODE_SYM2, 1.5f),
      KeySpec("\"", '"', 1f), KeySpec("'", '\'', 1f), KeySpec(":", ':', 1f),
      KeySpec(";", ';', 1f), KeySpec("!", '!', 1f), KeySpec("?", '?', 1f),
      KeySpec("/", '/', 1f),
      KeySpec("⌫", KeyAction.BACKSPACE, 1.5f, icon = Icon.Backspace)
    )),
    Row(listOf(
      KeySpec("ABC", KeyAction.MODE_ALPHA, 1.5f),
      KeySpec(",", ',', 1f),
      KeySpec("", KeyAction.SPACE, 5f),
      KeySpec(".", '.', 1f, longPress = listOf('!','?',',',';',':')),
      KeySpec("⏎", KeyAction.ENTER, 1.5f, icon = Icon.Enter)
    ))
  )
)
```

## Anexo C — Nomes dos tokens para `ColorScheme` do teclado

```kotlin
data class KeyboardColors(
  val kbBg: Color, val keyBg: Color, val keyBgPressed: Color, val keyFuncBg: Color,
  val accent: Color, val onAccent: Color, val label: Color, val labelSecondary: Color,
  val stripBg: Color, val stripText: Color, val stripSecondary: Color,
  val popupBg: Color, val popupLabel: Color, val disabled: Color,
  val borderSubtle: Color, val borderStrong: Color
)
```
