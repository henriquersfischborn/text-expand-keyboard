# D-EMOJI — Catálogo de emojis e painel

Notas de implementação do painel de emojis do Expansor: formato do asset, contagens, busca,
tom de pele, política de recentes e como ampliar a lista.

## 1. Origem dos dados e licença

- As **sequências** (code points) e a lista de quais emojis aceitam modificador de tom de pele
  vêm do arquivo de referência da Unicode:
  `https://unicode.org/Public/emoji/latest/emoji-test.txt`
  (versão baixada: **Emoji 18.0**, data 2026-04-30).
- Os **nomes em pt-BR e as palavras-chave foram escritos à mão** para este projeto. Nada foi
  copiado do Gboard ou de qualquer metadado proprietário.
- Licença: os dados da Unicode seguem os
  [Unicode Terms of Use](https://www.unicode.org/terms_of_use.html). Só as *sequências* são
  dados da Unicode; o texto que acompanha cada emoji é original do Expansor.
- Toda sequência do asset foi conferida contra o `emoji-test.txt`:
  `tools/build-emoji.ps1 -UnicodeData <caminho>/emoji-test.txt` valida que cada emoji é uma
  sequência **fully-qualified** (nenhuma sequência inventada, nenhuma composição inválida).

## 2. Arquivo do asset

`app/src/main/assets/emoji/emojis.json` — **118,4 KB** (121.211 bytes), UTF-8 sem BOM, JSON
plano gerado por script (nunca editado à mão).

```json
{
  "version": 1,
  "categories": [
    { "id": "carinhas", "label": "Carinhas", "emojis": [
      { "emoji": "😀", "name": "rosto sorridente",
        "keywords": ["sorriso", "alegre", "feliz", "smile", "happy", "grin"],
        "skinTones": false }
    ]}
  ]
}
```

- `id`: identificador estável da categoria (o painel escolhe o rótulo traduzido pelo id).
- `label`: rótulo pt-BR embutido, usado como *fallback* se o recurso não existir.
- `emoji`: a sequência UTF-8 completa, pronta para inserir.
- `name`: nome humano em pt-BR (também é `contentDescription` na grade).
- `keywords`: palavras em pt-BR **e** inglês, minúsculas, sem acento (a busca normaliza os dois
  lados). Mínimo de 2 por emoji, deduplicadas pelo gerador.
- `skinTones`: `true` quando o emoji oficialmente aceita U+1F3FB..U+1F3FF.

Formato JSON (e não um formato compacto próprio) por três motivos: o `kotlinx-serialization-json`
já é dependência do projeto, o arquivo é inspecionável/diffável e 118 KB é folgado para um asset
lido uma única vez. O tamanho fica bem abaixo do limite de ~600 KB.

## 3. Contagens (saída real de `tools/build-emoji.ps1`)

| # | Categoria                     | id           | Emojis |
|---|-------------------------------|--------------|--------|
| 1 | Recentes (em memória)         | `recentes`   | (runtime, não está no asset) |
| 2 | Carinhas                      | `carinhas`   | 116 |
| 3 | Pessoas                       | `pessoas`    | 157 |
| 4 | Animais e natureza            | `animais`    | 133 |
| 5 | Comidas e bebidas             | `comidas`    | 116 |
| 6 | Atividades                    | `atividades` | 81 |
| 7 | Viagem e lugares              | `viagem`     | 113 |
| 8 | Objetos                       | `objetos`    | 125 |
| 9 | Símbolos                      | `simbolos`   | 177 |
| 10| Bandeiras (subconjunto)       | `bandeiras`  | 58 |

**Total: 1.076 emojis**, dos quais **136** aceitam tom de pele. A faixa pedida era ~700-900; o
catálogo ficou maior porque as categorias de símbolos e pessoas ficariam estranhamente
incompletas com o corte, e o asset continua bem abaixo do limite de tamanho.

Como o `skinTones` é derivado: para cada emoji, remove-se o VS16 que segue a base (se houver),
insere-se o modificador **depois do primeiro code point** e confere-se se a sequência resultante
aparece como `fully-qualified` no `emoji-test.txt`. A regra importa: `🧑‍💻` só é tonalizável
como `🧑🏽‍💻` (modificador no meio, antes do ZWJ) e `☝️` como `☝🏽` (sem o seletor), então tanto
"acrescentar o tom no fim" quanto "remover todo VS16" marcariam 15+ emojis errado.

## 4. Gerador/validador: `tools/build-emoji.ps1`

Fonte editável: `tools/emoji-source.txt`, uma linha por emoji:

```
emoji|nome em pt-BR|palavra,palavra,palavra|tom
```

(`# categoria` inicia uma categoria; `tom` é 1 quando o emoji aceita modificador.)

```powershell
powershell -ExecutionPolicy Bypass -File tools/build-emoji.ps1
```

O script, em uma passada:

1. lê a fonte e valida **categoria conhecida**, **nome não vazio**, **≥ 2 palavras-chave**;
2. recusa **emoji duplicado** (comparação ordinal, sem a colação ICU que colapsa símbolos);
3. confere que cada emoji é **um único grapheme cluster** (elementos do `StringInfo` só podem
   continuar com ZWJ, seletor de tom, keycap, tag ou indicador regional);
4. opcionalmente (`-UnicodeData emoji-test.txt`) confere cada sequência contra a Unicode;
5. grava o JSON em UTF-8 **sem BOM** e o relê com `ConvertFrom-Json` para provar que ele abre;
6. imprime as contagens por categoria e o tamanho do asset.

Saída atual: `Emojis: 1076 | categorias: 9 | com tom de pele: 136 ... OK: asset valido.`

## 5. `core/emoji/EmojiRepository.kt`

- **Carregamento único e assíncrono**: `preload()` dispara `loadNow()` num escopo de background
  (`Dispatchers.Default` para o parse; o `AssetManager` é lido em `Dispatchers.IO`). O estado é
  publicado em `StateFlow<EmojiLoadState>` (`Idle`/`Loading`/`Ready`/`Failed`). Abrir o painel
  nunca bloqueia a thread principal e o asset não é lido de novo em nenhuma abertura.
- Falha de asset **não derruba o teclado**: o estado vira `Failed` e o painel mostra uma linha
  de aviso em vez de exceção.
- `categories()`, `search()`, `recordRecent()`, `recents()`, `applySkinTone()`, `recentsLimit`.
- Índice construído **uma vez no parse**: para cada emoji guardamos o nome e as palavras-chave
  já normalizados, além de um `Map` base→entrada para consultas O(1) (`entryOf`,
  `supportsSkinTone`).

### Busca

1. A consulta é normalizada: `Normalizer.NFD` → remoção de marcas combinantes → minúsculas →
   pontuação/espaços colapsados. Isso torna `coração`, `coracao` e `CORAÇÃO` a mesma coisa, e
   `pão` casa com `pao`.
2. Uma passada sobre o índice (1.076 itens), montando **quatro baldes** em vez de ordenar:
   prefixo do nome → prefixo de palavra-chave → trecho do nome → trecho de palavra-chave.
   Assim não há `Comparator` nem `sort` alocado por tecla.
3. Lista vazia para consulta em branco; teto de 60 resultados (o grid nunca passa disso).
4. O debounce de **120 ms** é responsabilidade do painel (`Handler`): rajadas de digitação
   custam **uma** varredura.

Testado: `coração`→❤️/💖, `coracao`→❤️, `cachorro`→🐶, `fogo`→🔥, `pizza`→🍕 (primeiro
resultado), `dog`/`fire`/`heart` (inglês), `brasil`→🇧🇷, teto e consulta vazia.

## 6. Tom de pele

- Cinco modificadores: U+1F3FB (mais claro) … U+1F3FF (mais escuro), em `SKIN_TONES`.
- `applySkinTone(base, tone)`: tira qualquer tom existente e insere o novo **logo depois do
  primeiro code point**, que é a posição que a Unicode define mesmo em sequências ZWJ
  (`🧑‍💻` + tom 3 = `🧑🏽‍💻`). Um VS16 (U+FE0F) que vinha depois da base é descartado, porque a
  forma qualificada com tom não o leva (`☝️` + tom 3 = `☝🏽`).
- Se o catálogo conhece o emoji e ele **não** aceita tom, o método devolve o próprio emoji —
  o painel nunca inventa uma sequência que a Unicode não define.
- `tone` fora de 1..5 (inclusive 0) significa "sem tom".
- No painel: toque longo num emoji com tom abre um `PopupWindow` com as 5 variações logo acima
  do dedo; escolher insere a variante. Toque longo em qualquer outro emoji **insere** o emoji
  (nunca um toque longo morto).

## 7. Recentes — política de privacidade

- **Somente em memória** (`ArrayList` dentro do `EmojiRepository`): nada é gravado em disco,
  nem em `DataStore`, nem em arquivo. Fechar o processo apaga a lista.
- Capacidade padrão **40**, ajustável por `recentsLimit` (0 desliga). Ordem: mais recente
  primeiro, **sem duplicatas** (tocar de novo move para o topo).
- Praticamente de graça por toque: `remove` + `add(0, …)` numa lista de ≤ 40 itens, sem I/O.
- A lista nunca é enviada para lugar nenhum e não guarda contexto (nem app de destino, nem
  horário): são só sequências de emoji.

## 8. Painel

O painel em uso no repositório é `ime/panels/VistaDoPainelDeEmoji.kt`
(`class VistaDoPainelDeEmoji(context, repository: EmojiRepository, colorsProvider: () -> KeyboardColors)`,
`LinearLayout` + `PainelDoTeclado` + `DestinoDeTextoDoPainel`), escrito por um agente paralelo sobre o
`EmojiRepository` e o asset deste trabalho: grade desenhada em `Canvas` (8 colunas, só as linhas
visíveis), busca com debounce, abas de categoria e `ExploreByTouchHelper` para acessibilidade.

> **Conflito de arquivos:** este agente chegou a implementar uma segunda versão do mesmo painel em
> `ime/panels/EmojiPanel.kt` (RecyclerView + `item_emoji.xml` + `PopupWindow` de tons). As duas
> declaravam `class VistaDoPainelDeEmoji`, o que é erro de redeclaração: o agente paralelo apagou
> `EmojiPanel.kt` e a implementação dele ficou. Para voltar atrás é preciso restaurar aquele
> arquivo **e** remover `VistaDoPainelDeEmoji.kt`, nunca os dois juntos.

Recursos do painel que ficam no repositório e são usados por qualquer implementação:

- `res/layout/emoji_panel.xml` (busca 34 dp + faixa de categorias 34 dp + grade) e
  `res/layout/item_emoji.xml` (`TextView` de 48 dp, glifo a 26 sp);
- `res/values/strings_emoji.xml` e `values-en/strings_emoji.xml` (`emoji_search_hint`,
  `emoji_cat_*`, `emoji_empty_*`, `emoji_skin_tone`, `emoji_insert_desc`).

Contrato comum a todo painel: **a janela do IME não é focável**, então um `EditText` ali dentro
não recebe teclas do sistema. Por isso o painel implementa `DestinoDeTextoDoPainel` (`acceptsText`,
`onText`, `onBackspace`, `onEnter`, `moveCursor`): o IME roteia o que o usuário digita para a
busca enquanto `acceptsText` for verdadeiro. Nada do que se digita ali pode vazar para o
aplicativo — o painel nunca toca no `InputConnection`.

**Lacuna conhecida:** a versão atual não implementa o seletor de tom de pele por toque longo
(ela abre uma pré-visualização ampliada). O `EmojiRepository` já entrega tudo o que falta para
isso: `supportsSkinTone(emoji)` decide se o toque longo abre o seletor, e
`applySkinTone(base, tone)` devolve as cinco variantes prontas — basta um `PopupWindow` com 5
`TextView` ancorado no glifo e, na escolha, `onEvent(PanelEvent.InsertText(toned))`.

## 9. Testes

`app/src/test/java/com/expansor/keyboard/emoji/EmojiRepositoryTest.kt` — 19 testes contra o
asset real (o mesmo arquivo que vai no APK):

- parse: 9 categorias na ordem oficial, contagem exata por categoria, total 1.076;
- integridade: nome/palavras-chave não vazios, palavras-chave únicas, emoji sem duplicata,
  UTF-16 bem formado, começo por caractere base, no máximo 11 code points, nenhum pré-tonalizado;
- busca: nomes e palavras pt-BR, palavras em inglês, insensibilidade a acento nos dois lados,
  consulta vazia, teto de resultados, prefixo do nome em primeiro lugar;
- tom de pele: code points exatos (`👍` + 3 = `👍🏽`), ZWJ preservado, recusa para quem não
  aceita, 5 variantes distintas e reversíveis para os 136 emojis com tom;
- recentes: ordem, dedupe, teto, limite padrão de 40, entrada vazia;
- carregamento: asset quebrado falha sem exceção e o parse acontece uma única vez.

## 10. Como adicionar mais emojis

1. Abra `tools/emoji-source.txt` e acrescente uma linha na categoria certa:
   `🙂|nome em pt-BR|palavra1,palavra2,palavra3|0` (ou `|1` se aceitar tom de pele).
2. Rode `powershell -ExecutionPolicy Bypass -File tools/build-emoji.ps1`.
   Se o emoji for inválido, o script aponta o nome e o motivo.
3. Para conferir contra a Unicode:
   `powershell -ExecutionPolicy Bypass -File tools/build-emoji.ps1 -UnicodeData caminho\emoji-test.txt -ValidateOnly`.
4. Atualize as contagens em `EmojiRepositoryTest.EXPECTED_COUNTS`/`EXPECTED_TOTAL` e rode
   `gradlew :app:testDebugUnitTest`.

Categoria nova: acrescente o cabeçalho `# nova` na fonte, o rótulo em
`res/values/strings_emoji.xml` (+ `values-en`), o `when` de `labelFor` no painel e a chave em
`$categoryLabels` do script.

## 11. Pendências para a integração

1. **Ligar o painel ao IME.** `ContainerDoApp` já expõe `emojiRepository` e `TecladoExpansor` já tem o
   gancho, mas `createEmojiPanel()` ainda devolve `null` (tecla de emoji não abre nada hoje).
   O que falta, seguindo o padrão dos outros painéis:

   ```kotlin
   private fun createEmojiPanel(): PainelDoTeclado {
       return VistaDoPainelDeEmoji(this, container.emojiRepository) { colors }.also {
           it.setOnEvent { event -> handlePanelEvent(event) }
           emojiPanel = it
       }
   }
   ```

   (o construtor real é `VistaDoPainelDeEmoji(context, repository, colorsProvider)`; confira o nome do
   setter de evento no arquivo do painel).
2. **Seletor de tom de pele no painel** — ver a lacuna descrita na seção 8.
3. O `Configuracoes.emojiRecentsLimit` (padrão 40) pode ser aplicado com
   `container.emojiRepository.recentsLimit = settings.emojiRecentsLimit` na criação do painel; o
   repositório já respeita valores entre 0 e 200.
4. Há um `conflito-VistaDoPainelDeEmoji.kt.bak` em `%TEMP%\ej\` — backup de uma versão intermediária do
   painel do agente paralelo, sem uso no repositório.
