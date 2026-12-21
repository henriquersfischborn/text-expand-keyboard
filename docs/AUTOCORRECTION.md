# Autocorreção e sugestões

Como o Expansor decide o que mostrar na faixa de sugestões, quando pode trocar uma palavra
sozinho e onde o corretor ortográfico do sistema entra — e onde ele nunca entra.

Código: `core/suggest/` (decisão), `core/lang/` (dados e índice), `core/typing/TypingEngine.kt`
(quem aplica a decisão no texto). Pesquisa que fundamenta: `docs/research/R3-autocorrect.md` e
`docs/research/D-CORRECT-notes.md`.

---

## 1. Três princípios que valem acima das regras

1. **Palavra conhecida nunca é corrigida.** O pior defeito de um teclado com autocorreção não é
   deixar um erro passar; é trocar uma palavra válida por outra. O motor verifica o léxico dos
   *dois* idiomas, o dicionário pessoal e a forma da palavra **antes** de considerar qualquer
   correção. Se houver dúvida, a palavra fica.
2. **Falhar fechado.** Campo sensível, léxico ainda carregando, token de comando, URL, e-mail,
   tudo em maiúsculas, CamelCase, palavra com dígito: em qualquer um desses casos o teclado não
   corrige e não sugere.
3. **Nada de rede, nada de histórico.** O motor roda inteiro no aparelho, sobre assets locais. O
   app não tem permissão `INTERNET`; não existe telemetria, nem registro de frases digitadas.

---

## 2. Níveis de autocorreção

`Settings.autocorrectLevel` tem três valores (`core/model/Settings.kt`), expostos em
**Configurações → Autocorreção**:

| Nível | O que faz |
|---|---|
| `OFF` (Desligada) | nunca substitui; a faixa continua sugerindo |
| `MODERATE` (Moderada) — padrão | corrige acento e erro de uma edição em palavra desconhecida |
| `AGGRESSIVE` (Agressiva) | também corrige erro de duas edições e abreviações frequentes (`vc` → `você`) |

Além do nível, a correção exige `Settings.autocorrect = true`; desligar essa opção é o
interruptor geral (o nível continua guardado).

---

## 3. Tabela de decisão (`PolicyAutocorrectEngine`)

O motor é consultado **uma vez por palavra**, no momento em que a palavra é confirmada (espaço,
pontuação, enter ou toque em outra tecla) — nunca a cada tecla. Portões, na ordem, todos
eliminatórios:

| # | Portão | Efeito |
|---|---|---|
| 1 | nível `OFF` | nada |
| 2 | palavra com menos de 2 caracteres | nada (`a`, `é`, `e` ficam) |
| 3 | forma protegida: TUDO MAIÚSCULO, `iPhone`, dígitos, `/ . @ :` | nada |
| 4 | o texto antes do cursor está dentro de URL ou e-mail | nada |
| 5 | token de comando (prefixo configurado) | nada |
| 6 | CamelCase | nada |
| 7 | dicionário pessoal | nada |
| 8 | léxico do idioma ainda não carregado | nada |
| 9 | **palavra conhecida por qualquer dos dois idiomas** | nada |

Passados os nove portões, a palavra é desconhecida e disputa candidatos:

| Situação | `MODERATE` | `AGGRESSIVE` |
|---|---|---|
| Só o acento difere de palavra conhecida (`nao` → `não`) | corrige | corrige |
| Candidato a 1 edição, frequência ≥ 100 (`qasa` → `casa`) | corrige | corrige |
| Candidato a 2 edições, frequência ≥ 20 (`cxa` → `casa`) | não | corrige se a margem passar |
| Abreviação: a palavra é subsequência do candidato (`hj` → `hoje`) | corrige se a margem ≥ 20× | idem |

Margens: `farMargin = 20` (o candidato distante precisa ser 20× mais frequente que o segundo
colocado da mesma classe), `touchMargin = 4` (quando a diferença é uma tecla vizinha no QWERTY,
4× basta). A dominância de 20× é reservada aos casos distantes de propósito: aplicá-la a erros de
uma edição impediria correções triviais (`csa` → `casa` tem `caso` como concorrente).

**Desfazer:** toda correção automática guarda a palavra original (`CorrectionRecord`). O primeiro
toque em ⌫ depois da correção restaura o que foi digitado, inclusive o espaço final e a pontuação
que veio depois (`não, ` → `nao, `). A faixa mostra a ação de desfazer enquanto ela existe.

---

## 4. Faixa de sugestões (`EngineSuggestionProvider`)

* Com a palavra sob o cursor: até `request.max` chips (teto de 6), ordenados por distância
  ortográfica — com acentos dobrados, `nao` e `não` empatam em zero — e depois por frequência.
* Se o melhor candidato difere do que foi digitado, **o texto digitado vira o primeiro chip**.
  Recusar a correção custa um toque; nunca é preciso reescrever a palavra.
* Palavra já conhecida aparece primeiro e não se repete entre os candidatos.
* **Capitalização espelhada**: `Qasa` → `Casa`; `cas` → `cas`/`caso`/`casa` conforme a caixa
  digitada. Tudo em maiúsculas é protegido da *correção*, mas ainda recebe *completação* — quem
  digita em caixa alta continua querendo sugestões.
* Sem palavra sob o cursor e com previsão de próxima palavra ligada: bigramas do modelo
  (`que` → `você`, `o`, `a`…). Sem bigrama conhecido, a faixa fica vazia — nunca há sugestão
  aleatória. Depois de fim de frase, a previsão vem capitalizada.
* Comandos: enquanto você digita um token (`/bom…`) a faixa **não** lista comandos por prefixo —
  ela fica vazia e só o comando completo ganha o chip de expansão. (Uma versão anterior deste
  documento prometia a lista por prefixo; ela nunca existiu no código. Ver `AUDIT_REPORT.md`.)
  Se você tocar num chip de comando favorito com um token em digitação, o chip **substitui** o
  token; antes ele era concatenado e o campo recebia `/boBom dia!`.
* A expansão funciona com o gatilho em qualquer caixa: `/BomDia` expande igual a `/bomdia`
  (`TypingEngine.expandCommandAtCursor`). A escolha "Automática" em Configurações prevalece sobre o
  "confirmar antes de expandir" do comando, porque naquele modo não há segundo toque para
  confirmar — e o token, uma vez commitado com o terminador, não pode mais ser expandido.

---

## 5. Sugestões bilíngues

`Settings.bilingualSuggestions` (padrão ligado) só mistura idiomas quando **todas** as condições
valem: o idioma principal não preencheu a faixa; a palavra não é conhecida pelo principal nem
pelo dicionário pessoal; e o portão de idioma (`LanguageGate`) aprova a palavra para o outro
idioma.

O portão padrão é conservador: aprova se a palavra existe literalmente no outro léxico ou se há
**evidência positiva** de marcadores daquele idioma (pt: `ã õ ç`, `nh`, `lh`, `ão`, `ções`; en:
`th`, `wh`, `gh`, `ck`, `sh`, `tion`, `ing`, `kn`, `wr`, `w`, `k`, `y`) em quantidade maior que a
do principal. Sem evidência, não mistura. Candidato estrangeiro nunca aparece se o principal
conhece a palavra (`casa` ↛ `cash`), e chips estrangeiros vêm sempre depois dos nacionais.

---

## 6. Aprendizado: dicionário pessoal

* O Expansor **não** guarda histórico de digitação. O único dado que sobrevive à sessão é o
  conjunto de palavras do dicionário pessoal (`filesDir/personal_dictionary.json`), que o usuário
  pode ver, editar e apagar em **Configurações → Dicionário pessoal**.
* **Como uma palavra é aprendida:** recusando uma correção — o usuário toca no chip com o que ele
  mesmo digitou. É o sinal mais claro de que a palavra é dele. Aprendem-se apenas palavras com
  pelo menos 3 caracteres, formadas por letras/apóstrofo/hífen, e nunca em campo sensível.
* **Quando não se aprende:** `Settings.userWordLearning = false`, campo de senha/`noSuggestions`,
  campo com `IME_FLAG_NO_PERSONALIZED_LEARNING` (incógnito do app), campo numérico.
* Palavras do dicionário pessoal nunca são corrigidas e sempre contam como conhecidas nos dois
  idiomas.

---

## 7. Corretor ortográfico do sistema (opcional)

`SystemSpellCheckerProvider` consulta `TextServicesManager.newSpellCheckerSession` — a única
superfície pública do Android que devolve palavras, e a única "integração com o Google" que
existe de fato (ver `docs/RESEARCH.md` §3).

O que ele **é**: o corretor que o aparelho tem selecionado, consultado de forma assíncrona para
acrescentar candidatos quando o léxico local não tem nada bom.

O que ele **não é**: não é o motor do Gboard, não conhece o histórico do usuário, não prevê a
próxima palavra, não tem latência de digitação. Por isso:

* nunca bloqueia: a faixa aparece sem ele e ele só acrescenta se chegar a tempo;
* **timeout rígido de 250 ms**; estourou, a consulta é cancelada e devolve lista vazia;
* **cancelamento por geração**: consulta nova invalida a anterior e resposta atrasada é
  descartada (a faixa nunca pisca com resultado velho);
* exatamente um callback por consulta, mesmo em erro, serviço ausente ou exceção;
* nunca em campo sensível e nunca com `Settings.systemSpellChecker = false`;
* se o aparelho não tiver nenhum corretor instalado, degrada em silêncio.

Só entra em palavras com 4 caracteres ou mais (`MIN_WORD_FOR_SYSTEM_SPELLCHECK`).

---

## 8. Campos em que nada acontece

| Situação | Sugestões | Autocorreção | Aprendizado | Suplemento do sistema |
|---|---|---|---|---|
| Campo de senha (`TYPE_TEXT_VARIATION_PASSWORD`, `WEB_PASSWORD`, `VISIBLE_PASSWORD`, `NUMERIC_PASSWORD`) | não | não | não | não |
| `IME_FLAG_NO_PERSONALIZED_LEARNING` (incógnito do app) | sim | sim | **não** | não |
| `TYPE_TEXT_FLAG_NO_SUGGESTIONS` | não | não | não | não |
| Campo numérico / telefone | não | não | não | não |
| Campo de e-mail / URI | não | não | não | não |
| Campo de busca, multiline, texto livre | sim | sim | sim | sim |

O mapeamento está em `core/input/EditorProfile.kt` → `core/input/FieldProfile.kt`, e é recalculado
em `onStartInput` **e** em `onCreateInputView` (a ordem dos dois callbacks não é garantida pelo
framework).

---

## 9. Orçamento de tempo

Alvo: **menos de 5 ms por consulta** na thread do IME. Como isso é perseguido:

* `SuggestionCache` evita refazer a mesma consulta (comparação campo a campo, sem alocar chave);
* o léxico é consultado uma vez por idioma por consulta, pedindo no máximo 12 candidatos;
* distância de edição limitada a 2, com saída antecipada por linha;
* o merge bilíngue só roda quando o idioma principal ficou abaixo do pedido;
* `AccentTable` (≈45 entradas) só é consultado depois de a palavra falhar no léxico, e sempre
  confirmado por `contains`;
* nada de IO: o léxico é carregado fora da thread principal e o motor só lê memória.

Números medidos nesta máquina e no emulador estão em [`PERFORMANCE.md`](PERFORMANCE.md).

---

## 10. Onde ajustar

| Quero | Onde |
|---|---|
| mudar o nível | Configurações → Autocorreção (ou `Settings.autocorrectLevel`) |
| desligar tudo | Configurações → Autocorreção (interruptor geral) |
| desligar só a previsão de próxima palavra | Configurações → Previsão de próxima palavra |
| desligar só o corretor do sistema | Configurações → Corretor ortográfico do sistema |
| desligar só o aprendizado | Configurações → Aprender palavras novas |
| ensinar uma palavra à mão | Configurações → Dicionário pessoal |
| mudar margens/frequências | `PolicyAutocorrectEngine` (constantes no companion) |
| mudar quantidade de chips | `EngineSuggestionProvider` / `Settings` (`maxSuggestionChips` no pedido) |

---

## 11. Limites conhecidos (honestos)

* O léxico é de 46 mil palavras por idioma: nomes próprios incomuns, gírias e vocabulário
  técnico não estão lá — nesses casos o teclado sugere, mas não corrige.
* Não há modelo de linguagem neural: a previsão de próxima palavra vem de bigramas contados em
  corpus público. É boa para frases comuns, limitada fora delas.
* O corretor do sistema varia por aparelho e pode simplesmente não existir; o produto funciona
  sem ele.
* A política foi calibrada para pt-BR + inglês. Um terceiro idioma exigiria assets e ajuste de
  portão — a arquitetura suporta, o produto hoje não traz os dados.
