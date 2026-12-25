# Privacidade e segurança

Um teclado vê tudo o que você digita. Este documento descreve, sem promessas genéricas, o que o
Expansor faz com esses dados, como isso é garantido no código e o que foi verificado.

## 1. Resumo

| Pergunta | Resposta |
|---|---|
| O app pode acessar a internet? | **Não.** Não declara `android.permission.INTERNET`. Sem essa permissão o kernel bloqueia qualquer socket. |
| Guarda histórico de digitação? | **Não.** Nenhum texto digitado é gravado; não existe tabela, arquivo ou contador de digitação. |
| Usa acessibilidade? | **Não.** Nenhum `AccessibilityService`, nenhuma permissão `BIND_ACCESSIBILITY_SERVICE`. |
| Tem telemetria/analytics/anúncios? | **Não.** Nenhum SDK de terceiros além do AndroidX/Compose. |
| Lê a área de transferência? | Só quando você abre o painel de transferência, e só enquanto o teclado está visível. Fica na memória, nunca em disco. |
| Envia dados para o Google? | **Não.** O teclado não tem permissão de internet. O corretor opcional do sistema é um app de terceiros, chamado pela API pública do Android, e o teclado não o consulta em campos sensíveis nem em campos que pedem `IME_FLAG_NO_PERSONALIZED_LEARNING`. |
| Funciona em modo avião? | **Sim**, integralmente. |

## 2. Permissões declaradas

| Permissão | Por quê |
|---|---|
| `android.permission.VIBRATE` | feedback tátil das teclas |

É a **única** permissão de runtime normal do app. O serviço de teclado exige
`android.permission.BIND_INPUT_METHOD` (concedida pelo sistema, não pelo usuário) e nada mais.

Não são declaradas: `INTERNET`, `ACCESS_NETWORK_STATE`, `RECORD_AUDIO`, `READ_CONTACTS`,
`READ_SMS`, `ACCESS_FINE_LOCATION`, `QUERY_ALL_PACKAGES`, `READ/WRITE_EXTERNAL_STORAGE`,
`SYSTEM_ALERT_WINDOW`.

## 3. O que é armazenado (e onde)

Tudo no armazenamento privado do app (`/data/data/com.expansor.keyboard/`), inacessível a outros
apps sem root:

| Dado | Arquivo | Conteúdo |
|---|---|---|
| Comandos | `files/commands.json` | apenas o que você cadastrou |
| Dicionário pessoal | `files/personal_dictionary.json` | palavras que você adicionou **ou** que você ensinou recusando uma correção |
| Frases pessoais | `files/frases_pessoais.tsv` | pares de palavras vizinhas que você confirmou (`oi` → `bom`) e a contagem de cada par — nunca a frase |
| Configurações | DataStore (`datastore/settings.preferences_pb`) | preferências de teclado |
| Emojis recentes | `files/emoji_recents.json` (opcional, só glifos) | até 40 emojis |
| Backup | onde você escolher, via seletor de arquivos | comandos + configurações + dicionário (as frases aprendidas **não** saem do aparelho, nem no backup) |

Não existe: histórico de digitação, log de teclas, frases inteiras em cache, lista de apps usados,
base de contatos, gravação de áudio. Do que você escreve, só sobrevive o **par de palavras** que o
teclado usou para aprender a prever a próxima (`oi` → `bom`): sem a frase, sem data, sem o campo de
origem, com teto de 4000 pares, apagável em Configurações → Dicionário pessoal e desligável em
Configurações → *Frases que eu uso*.

## 4. Campos sensíveis

`PerfilDoEditor.ehSeguro(tipoDeEntrada)` é a única definição usada por todo o código:

```kotlin
TYPE_CLASS_TEXT  + TYPE_TEXT_VARIATION_PASSWORD
TYPE_CLASS_TEXT  + TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
TYPE_CLASS_TEXT  + TYPE_TEXT_VARIATION_WEB_PASSWORD
TYPE_CLASS_NUMBER + TYPE_NUMBER_VARIATION_PASSWORD
```

Com `seguro = true`, o `PerfilDoCampo` desliga, no motor (não apenas na interface):

- sugestões e previsão da próxima palavra (`sugestoesPermitidas = false`);
- autocorreção (o `MotorDeDigitacao` não chama o motor de correção);
- expansão de comandos (`expansoesPermitidas = false` — o chip nem aparece, `expandirComando()`
  retorna `false` e o painel de comandos se recusa a abrir: ele mostraria os seus textos, muitos
  deles senhas ou dados pessoais);
- aprendizado (`aprendizadoPermitido = false`);
- consulta ao corretor do sistema (nunca é feita).

O painel de **área de transferência** continua disponível em campo de senha, de propósito: colar
uma senha que você acabou de copiar é um uso legítimo. O que fica na tela é o conteúdo que você
mesmo copiou, e a lista continua só na memória.

O app ainda respeita `IME_FLAG_NO_PERSONALIZED_LEARNING` e
`TYPE_TEXT_FLAG_NO_SUGGESTIONS`: ambos marcam o campo como "não alimente mecanismos de
aprendizado" e o teclado obedece — inclusive sem consultar o corretor do sistema.

### O que o teclado aprende

Quando você **recusa** uma correção (toca no chip com a palavra que você digitou), o Expansor
guarda essa palavra no dicionário pessoal, porque esse é o sinal mais claro de que a palavra é
sua. É um dos dois aprendizados do teclado: uma palavra, sem contexto, sem a frase, sem o app onde
foi digitada (o outro são as frases, logo abaixo). Nunca acontece em campo de senha, campo numérico, campo com
`IME_FLAG_NO_PERSONALIZED_LEARNING`, nem com "Aprender palavras novas" desligado
(`Configuracoes.aprendizadoDePalavras`). O arquivo é o `personal_dictionary.json`, que você pode ver,
editar e apagar em Configurações → Dicionário pessoal.

O segundo, e último, aprendizado é o **modelo de frases**: cada vez que você confirma uma palavra,
o teclado anota o par que ela formou com a anterior (`oi` → `bom`) para sugerir a próxima palavra de
uma frase que você já começou. Fica em `frases_pessoais.tsv`, com teto de 4000 pares, sem a frase,
sem data e sem o campo de origem; não roda em campo de senha, numérico, com
`IME_FLAG_NO_PERSONALIZED_LEARNING`, nem com *Frases que eu uso* desligado
(`Configuracoes.aprenderFrasesPessoais`). Configurações → Dicionário pessoal mostra quantos pares
existem e apaga todos de uma vez.

Campos numéricos e de URL também não recebem sugestões nem expansões, porque ali não fazem sentido.

## 5. Área de transferência

- O `ClipboardManager` é lido **apenas quando o painel de transferência é aberto**
  (`VistaDoPainelDeCopias.aoAbrir` → `iniciarObservacao`; ao fechar ou ao esconder o teclado,
  `pararObservacao`). A versão anterior lia o clip a cada aparição do teclado — a revisão de
  privacidade apontou a contradição com esta tabela e o comportamento foi corrigido.
- Os itens ficam **em memória**, no máximo 20, e desaparecem quando o processo do teclado termina.
- Nada é gravado em disco, nada é enviado a lugar nenhum, e "Limpar" apaga a lista na hora.
- Um item é ignorado se for maior que 4.000 caracteres.

## 6. Logs

O código não registra conteúdo de campo de texto. O que pode aparecer no `logcat` é apenas o que o
próprio framework Android registra (`ImeTracker`, ciclo de vida). Não há `Log.d` com texto do
usuário, e nenhuma exceção é registrada com o conteúdo do campo: os `catch` usam a exceção sem
mensagem derivada do texto.

## 7. Rede

- Não existe permissão de internet, então não há caminho técnico para vazamento, mesmo que um dia
  alguém adicione uma biblioteca de rede por engano.
- O corretor do sistema (`SpellCheckerSession`) é **um app de terceiros** — nas ROMs com serviços
  do Google, um app com acesso à rede — chamado pela API pública do Android. Não é possível
  garantir pelo lado do teclado que ele rode localmente, e é por isso que:
  * ele é opcional e pode ser desligado em **Configurações → Sugestões e correção → Corretor do
    sistema**;
  * o teclado **não o chama** em campo de senha, numérico, de URL, nem em campo que pediu
    `IME_FLAG_NO_PERSONALIZED_LEARNING` (`PerfilDoCampo.corretorDoSistemaPermitido`);
  * uma resposta que chega atrasada, depois de o usuário mudar de campo, é descartada: o callback
    carrega o id da sessão de campo em que o pedido foi feito.
- Nenhum texto de campo é enviado para servidores pelo teclado, nem "apenas para melhorar o
  produto".

## 8. Backup

- Exportação manual, pelo seletor oficial de arquivos; sem sincronização automática.
- `android:allowBackup="false"` e regras de `data_extraction_rules` excluem tudo do backup em
  nuvem do Google — os dados só saem do aparelho se você exportar e compartilhar o arquivo.
- O arquivo exportado fica legível (JSON) de propósito: você pode abrir, editar e auditar.

## 9. Superfície de ataque e dependências

- Dependências: AndroidX (core, appcompat, activity, lifecycle, recyclerview, customview),
  Compose (UI, Material 3), DataStore, kotlinx-coroutines e kotlinx-serialization. Todas Apache-2.0
  ou MIT, sem SDK de anúncio, análise ou rastreamento.
- Sem código nativo (não há `.so`), o que elimina uma classe inteira de problemas de memória.
- `android:exported` só é `true` no serviço do teclado (exigido pelo sistema) e na `AtividadePrincipal`
  (launcher). Não há `ContentProvider`, `BroadcastReceiver` exportado nem `WebView`.
- Todo arquivo importado é JSON validado com `ignoreUnknownKeys` e limites de tamanho; um arquivo
  corrompido é rejeitado com mensagem, nunca aplicado pela metade.

## 10. O que foi verificado (e o que não foi)

Verificado no emulador Android 15 (x86_64):

- `aapt dump permissions` do APK: apenas `VIBRATE`;
- digitação em campo de senha sem sugestões, sem correção e sem expansão;
- nenhuma conexão de rede possível (a permissão não existe no manifesto).

Não verificado (documentado como pendente):

- comportamento em aparelho real com GMS completo (o corretor do sistema pode estar presente lá);
- auditoria por ferramenta externa de análise estática (não instalada nesta máquina).
