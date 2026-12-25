# D-CORRECT — sugestões, autocorreção e spell checker do sistema

Notas do agente **D-CORRECT**. Cobre o lado *decisão* do teclado: o que aparece na faixa de
sugestões, quando o teclado pode trocar uma palavra sozinho e como o corretor ortográfico do
Android entra (e não entra) nisso.

Código: `app/src/main/java/com/expansor/keyboard/core/suggest/` (nada fora dessa pasta foi
alterado). Testes: `app/src/test/java/com/expansor/keyboard/suggest/`.

---

## 1. Peças

| Arquivo | Papel |
| --- | --- |
| `EngineSuggestionProvider` | monta os chips da faixa (`SuggestionProvider`) |
| `PolicyAutocorrectEngine` | decide se a palavra pode ser trocada ao ser confirmada (`AutocorrectEngine`) |
| `SystemSpellCheckerProvider` | consulta assíncrona ao corretor ortográfico do sistema |
| `SuggestionCache` | cache da última consulta (palavra + idioma) |
| `WordShape` / `TypoMath` | capitalização, acentos, distância de edição, vizinhança de teclas |
| `LanguagePlausibility` | portão do merge bilíngue (`LanguageGate`) |
| `AccentTable` | piso de restauração de acento para o pt-BR |
| `Candidate` / `CandidateCollector` | representação comum do que o `Lexico` ofereceu, usada pelos dois motores |

Tudo é Kotlin puro (exceto `SystemSpellCheckerProvider`, que fala com `TextServicesManager`):
roda na thread do IME, sem IO, sem alocação relevante.

---

## 2. Tabela de política — o que é corrigido em cada nível

O motor só chega às regras de correção se **todos** os portões abaixo passarem. Eles falham
*fechado*: na dúvida, a palavra é mantida.

Ordem em `PolicyAutocorrectEngine.decide`:

| # | Portão | Efeito |
| --- | --- | --- |
| 1 | nível `OFF` | nada é corrigido |
| 2 | palavra com menos de 2 caracteres | nada (`a`, `e`, `é` ficam) |
| 3 | `RegrasDeTexto.isProtectedWord` — TUDO MAIÚSCULO, `iPhone`, dígitos, `/`, `.`, `@`, `:` | nada |
| 4 | `RegrasDeTexto.insideUrlOrEmail` no texto antes do cursor | nada |
| 5 | token de comando (prefixo configurado, `/` por padrão) | nada |
| 6 | CamelCase (`QaseCasa`) | nada |
| 7 | dicionário pessoal | nada |
| 8 | `Lexico` não carregado para o idioma | nada |
| 9 | **palavra conhecida pelo léxico** (em qualquer dos dois idiomas) | nada — regra central |

Depois disso:

| Situação | `MODERATE` | `AGGRESSIVE` | `reason` |
| --- | --- | --- | --- |
| Só o acento difere de uma palavra **conhecida** (`nao` → `não`) | corrige | corrige | `diacritics` |
| Candidato a distância 1 (`qasa` → `casa`, `csa` → `casa`), frequência ≥ 100 | corrige | corrige | `typo-1` |
| Candidato a distância 2 (`cxa` → `casa`), frequência ≥ 20 | **não** | corrige se a margem passar | `typo-2` |
| Abreviação: a palavra digitada é uma subsequência do candidato (`hj` → `hoje`, `vc` → `você`), frequência ≥ 100 / 20 | corrige se a margem for ≥ 20× | idem | `frequency` |

Margens (`PolicyAutocorrectEngine`):

* `moderateMinFrequency = 100`, `aggressiveMinFrequency = 20` — piso de frequência do candidato;
* `farMargin = 20` — um candidato de distância 2, ou uma abreviação, precisa ser **20× mais
  frequente** que o segundo colocado da mesma classe;
* `touchMargin = 4` — se a diferença for um erro de digitação em teclas vizinhas do QWERTY
  (`TypoMath.isTouchTypo`), 4× basta.

**Desvio consciente da regra "20× sempre":** aplicar 20× também aos candidatos de distância 1
impediria correções que qualquer teclado faz — `csa` → `casa` compete com `caso`
(1200 × 900 no fixture), e nenhuma das duas seria aceita. Por isso a dominância de 20× foi
reservada aos casos *distantes* (distância 2 e abreviações), onde ela realmente filtra
palpites ruins; nas correções de 1 edição a decisão é "o mais frequente entre os vizinhos",
com piso de frequência e preservação de caixa.

---

## 3. A regra que segura tudo: palavra conhecida nunca é corrigida

```
if (safeContains(lex, word, language)) return AutocorrectDecision.NONE
```

É a diferença entre um teclado confiável e um teclado que "conserta" o que estava certo. O modo
de falha clássico de autocorreção não é deixar passar um erro — é trocar uma palavra válida por
outra. Toda a política é construída em volta dessa linha:

* o passo 1 já elimina maiúsculas totais, CamelCase, dígitos e URLs;
* o passo 9 elimina qualquer coisa que o léxico reconheça — inclusive palavras do *outro*
  idioma, para que um usuário bilíngue não veja `house` virar `hoje`;
* o dicionário pessoal (passo 7) vem antes: nomes próprios e marcas nunca são tocados;
* só a palavra **desconhecida** entra na disputa por candidatos.

Consequência intencional: se o léxico não carregou, o teclado não corrige nada. Corrigir sem
dicionário é adivinhar.

---

## 4. Faixa de sugestões

Regras de `EngineSuggestionProvider.suggest`:

1. campo seguro, `suggestionsEnabled = false`, palavra protegida (dígitos, `@ / . :`, CamelCase),
   contexto de URL/e-mail e token de comando devolvem lista vazia;
2. com palavra sob o cursor: candidatos do `Lexico` (até 12 pedidos, no máximo `request.max`
   exibidos), ordenados por **distância (com acentos dobrados: `nao`/`não` = 0)** e depois por
   frequência;
3. se o melhor candidato for diferente do que foi digitado, o próprio texto digitado vira o
   **primeiro chip** (`SuggestionKind.TYPED_WORD`): recusar a correção custa um toque;
4. se a palavra digitada já é conhecida, ela aparece primeiro como `CURRENT_WORD` e não é
   repetida entre os candidatos;
5. no máximo `request.max` chips (teto interno de 6), nunca duplicados (comparação sem caixa);
6. **capitalização preservada**: `Qasa` → `Casa`, `CAS` → `CASA`/`CASO` (só a caixa é espelhada;
   `CASA` continua protegido da autocorreção pela regra do passo 3 acima);
7. sem palavra sob o cursor e com `nextWordPrediction`: bigramas de `Lexico.predictNext`; sem
   bigrama, lista vazia — nunca uma sugestão aleatória. Depois de fim de frase, a previsão vem
   capitalizada.

> Nota sobre maiúsculas: `RegrasDeTexto.isProtectedWord` protege TUDO MAIÚSCULO contra *correção*.
> Para a faixa a decisão é outra — quem digita em caixa alta continua querendo completação, então
> os chips são gerados espelhando a caixa. A divergência é deliberada e está testada
> (`capitalisation is mirrored` / `all caps words are never corrected`).

---

## 5. Sugestões bilíngues: como não viram mistura

`settings.bilingualSuggestions` só entra em cena quando todas as condições valem:

1. o idioma principal **não** preencheu `max` chips;
2. a palavra digitada **não** é conhecida pelo idioma principal (nem pelo dicionário pessoal);
3. o `LanguageGate` aprova a palavra para o outro idioma.

O portão padrão (`LexiconLanguageGate`) é conservador de propósito:

* aprova se a palavra é literalmente conhecida no outro idioma;
* senão, exige **evidência positiva** de marcadores daquele idioma (pt: `ã õ ç á â ê`, `nh`,
  `lh`, `ão`, `ções`; en: `w k y`, `th`, `wh`, `gh`, `ck`, `sh`, `tion`, `ing`, `kn`, `wr`) e que
  essa evidência seja maior que a do idioma principal;
* sem evidência, não mistura.

Além disso, um candidato estrangeiro nunca é mostrado se o idioma principal conhece aquela
palavra (evita `casa` → `cash`), e os chips estrangeiros sempre vêm **depois** dos principais.

O portão é um `fun interface` (`LanguageGate`): quando o `LanguageDetector` do pacote `core/lang`
estiver pronto, ele pluga em uma linha, sem tocar neste pacote:

```kotlin
val gate = LanguageGate { word, language -> detector.detect(word, dialect) == language }
```

---

## 6. Corretor ortográfico do sistema

`SystemSpellCheckerProvider` usa `TextServicesManager.newSpellCheckerSession` (API oficial,
`android.view.textservice`) e devolve candidatos de forma **assíncrona**.

**O que isso é:** o serviço de corretor ortográfico que o *aparelho* tem selecionado — na maioria
das vezes o `SpellCheckerService` do AOSP, às vezes o de um pacote de idioma. É uma consulta de
dicionário que devolve algumas palavras.

**O que isso não é:** não é o motor do Gboard. Não conhece o histórico do usuário, não aprende,
não prevê a próxima palavra e não tem latência calibrada para digitação. Por isso é
**suplemento**, nunca substituto do motor local — e nunca no caminho crítico do toque.

Garantias implementadas (todas testadas com fakes no JVM):

* **exatamente um callback por chamada**: resultado, timeout, cancelamento, serviço indisponível,
  exceção — tudo termina em um `onResult`, no máximo uma vez;
* **timeout rígido** de 250 ms (`DEFAULT_TIMEOUT_MS`): estoura → `onResult(emptyList())` e
  `cancel()` no serviço;
* **cancelamento por geração**: uma consulta nova liquida a anterior com lista vazia, e uma
  resposta atrasada da geração antiga é descartada (a faixa nunca pisca com resultado velho);
* **nunca em campo seguro**, **nunca** com `settings.systemSpellChecker = false`
  (`requestFor` checa os dois);
* falha, indisponibilidade ou `NullPointerException` de um serviço quebrado degradam em silêncio;
* `close()` derruba a sessão e silencia chamadas posteriores.

A dependência do Android fica atrás de duas costuras mínimas — `SpellService` e
`TimeoutScheduler` — e por isso a lógica de geração/timeout/cancelamento é testada na JVM.

---

## 7. Latência

Alvo: **menos de 5 ms por consulta** na thread do IME.

* nenhuma alocação evitável: a comparação da última consulta em `SuggestionCache` é feita campo a
  campo, sem montar chave; listas de resultado são reaproveitadas (`emptyList()` compartilhado);
* o `Lexico.suggest` é chamado **uma vez** por idioma por consulta (12 candidatos, não a lista
  inteira); `contains`/`frequency` são O(1) no contrato do `Lexico`;
* distância de edição limitada (`max = 2`), com saída antecipada por linha — palavras curtas,
  duas linhas de `IntArray`;
* o merge bilíngue só roda quando o idioma principal ficou abaixo de `max`, ou seja, nunca nas
  consultas "cheias";
* `AccentTable` é um `HashMap` de ~45 entradas, consultado só quando a palavra já falhou no
  léxico — e sempre confirmado por `Lexico.contains`;
* o corretor do sistema é assíncrono e nunca bloqueia; a faixa aparece sem ele e ele chega
  depois, se chegar.

---

## 8. Como melhorar a qualidade depois

1. **Modelo de linguagem de verdade** (bigrama → trigrama com poda): hoje `predictNext` é só
   bigrama. Trigramas com `RegrasDeTexto.wordBeforeLast` melhoram muito a previsão e a escolha entre
   candidatos com a mesma distância (`csa` → `casa` vs `caso`).
2. **Aprender com as escolhas do usuário**: cada vez que alguém toca no segundo chip em vez do
   primeiro, ou desfaz uma correção, isso é um voto. Um contador por (palavra digitada → palavra
   escolhida), por idioma, resolveria os casos ambíguos que hoje são decididos só por
   frequência. Pode começar como um "personal dictionary" de correções recusadas.
3. **Modelo de toque**: usar o centro real das teclas e o histórico de toques para estimar a
   probabilidade de cada substituição, em vez da vizinhança binária do QWERTY que
   `TypoMath.isTouchTypo` usa hoje.
4. **Custo de acento como 0,5**: hoje a restauração de acento exige que a palavra acentuada
   exista no léxico; um léxico com dobra de acento (índice na forma sem acento) tornaria o
   `AccentTable` desnecessário.
5. **Ligar o corretor do sistema como resgate**: quando o motor local devolver vazio e existir
   um serviço de corretor disponível, pedir a ele em paralelo — mantendo o resultado local
   como autoritativo e descartando o externo se chegar depois de 250 ms.
6. **Portão de idioma com o detector real**: trocar `LexiconLanguageGate` pelo
   `LanguageDetector` do pacote `core/lang` quando ele existir (a costura já está pronta).
7. **Métricas offline**: uma lista de mil erros reais (com o que o usuário quis dizer) rodando
   como teste de regressão mede "corrigiu o que devia" e "não tocou no que estava certo" —
   as duas métricas que realmente importam.
