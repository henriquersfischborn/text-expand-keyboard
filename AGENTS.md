# AGENTS.md

Instruções compartilhadas para **qualquer** agente de IA ou pessoa que trabalhe neste repositório.
O `CLAUDE.md` apenas aponta para cá: este é o documento único, para não haver duas versões da verdade.

Se algo aqui conflitar com uma instrução dada pelo dono do projeto na conversa, **a conversa vence**;
depois atualize este arquivo para registrar a nova regra.

---

## 1. O que é este projeto

Teclado Android (IME) nativo em Kotlin, chamado **Expansor**, com expansão de texto: digitar
`/bomdia` substitui pela frase configurada, com variáveis. Um único APK contém dois programas que
compartilham o mesmo processo e os mesmos objetos em memória:

| Programa | Pacote | Interface |
|---|---|---|
| O teclado | `ime/` | `InputMethodService`, desenhado com `Canvas` |
| O app de gestão | `ui/` | Compose + Material 3 |
| As regras dos dois | `core/` | Kotlin sem UI nem Compose (as bordas de armazenamento/asset usam `Context`) |

Construído do zero, sem NDK, sem serviço de acessibilidade, sem permissão `INTERNET`.

---

## 2. Regra zero: leia antes de escrever

Não carregue a documentação inteira. Carregue só o que a tarefa exige:

| Se a tarefa envolve… | Leia | Não leia |
|---|---|---|
| Qualquer mudança de código | `docs/ARCHITECTURE.md` §1–2 (camadas) | `docs/research/**` |
| O teclado, teclas, desenho, gestos | `docs/ARCHITECTURE.md` §3, `docs/KEYBOARD_DESIGN.md` | `docs/AUDIT_REPORT.md` |
| Sugestão, autocorreção, dicionários | `docs/AUTOCORRECTION.md`, `docs/ARCHITECTURE.md` §6 | `docs/PRIVACY.md` |
| Comandos, gatilhos, variáveis | `docs/ARCHITECTURE.md` §4–5, `docs/USER_GUIDE.md` | — |
| App de gestão (telas, ViewModels) | `docs/ARCHITECTURE.md` §2, §10 | `docs/AUTOCORRECTION.md` |
| Persistência, backup, migração | `docs/ARCHITECTURE.md` §7, §12 | — |
| Privacidade ou permissões | `docs/PRIVACY.md` | — |
| Instalação, ADB, assinatura | `docs/INSTALLATION.md` | — |
| Dados linguísticos, licenças | `docs/THIRD_PARTY_LICENSES.md`, cabeçalho de `tools/build-lexicon.ps1` | — |
| Entender o *porquê* de uma decisão antiga | `docs/AUDIT_REPORT.md`, `docs/research/**` | — |
| Saber o que já quebrou | `docs/BUGS.md` | — |

Histórico de bugs, decisões descartadas e medições: consulte, mas **nunca trate como estado atual**
(veja §8).

---

## 3. Regras de arquitetura (invioláveis)

A tabela de camadas de `docs/ARCHITECTURE.md` §2 dá o desenho geral; **onde ela divergir do
código, vale este §3** (e a divergência é um bug a registrar em `docs/BUGS.md`). O que nunca pode
acontecer:

1. **`core/` não conhece UI.** O que pode e o que não pode, verificado no código:

   | Pacote | Pode importar | Proibido |
   |---|---|---|
   | `core/model`, `core/expansion`, `core/text` | só Kotlin/JVM | qualquer `android.*` |
   | `core/input`, `core/typing` | **apenas constantes** do framework (`InputType`, `EditorInfo`, `KeyEvent`) | `android.view.View`, `android.widget`, `Activity`, `InputMethodService` |
   | `core/lang`, `core/suggest`, `core/store`, `core/backup`, `core/clipboard`, `core/emoji` | `Context`, assets, arquivos, serviços de plataforma (`TextServicesManager`) — são os adaptadores de borda | `View`, `Activity`, `androidx.compose.**`, `InputMethodService` |

   O que nunca acontece em `core/`, em nenhum pacote: Compose, `Activity`, widget ou referência ao
   teclado (`ime/`). É o que sustenta os 357 testes rodando na JVM em segundos — se um deles passar
   a exigir emulador, a regra foi quebrada.
2. **`ui/` não importa `ime/`** (exceto constantes de cor de `TemaDoTeclado`).
3. **`ime/` não usa Compose.** O teclado é `View` + `Canvas` por latência.
4. **`MotorDeDigitacao` fala com o campo por `SessaoDeEntrada`**, nunca por `InputConnection`
   direto. Testes usam `SessaoDeEntradaFalsa`.
5. **Nenhuma permissão nova.** O app não declara `INTERNET`, e não deve. Se uma tarefa "precisa"
   de rede, a resposta é não; escale para o dono do projeto.
6. **Dado sensível:** campo seguro (`PerfilDoCampo.seguro`), numérico, URL ou e-mail desliga
   sugestão, autocorreção, expansão e aprendizado. Essa checagem mora no perfil do campo, não na UI.
7. **O único texto persistido é o que o usuário escreveu em palavras, nunca a frase.** Dois dados
   crescem, e os dois ficam só no aparelho: o **dicionário pessoal** (por ação explícita do usuário)
   e o **modelo de frases pessoais** — pares de palavras vizinhas que ele confirmou (`oi` → `bom`) e
   a contagem de cada par, para prever a próxima palavra. O modelo de frases não guarda a frase, a
   ordem além do par, a data, o campo de origem nem o que veio antes do par; é desligado por
   configuração (`Configuracoes.aprenderFrasesPessoais`), nunca roda em campo seguro/incógnito, tem
   teto fixo de pares e é apagável em Configurações → Dicionário pessoal. Ver `docs/PRIVACY.md`.
8. **Nada de `Log` com conteúdo de campo de texto.**

---

## 4. Compatibilidade de dados (quebra silenciosa)

Estas mudanças compilam, passam nos testes e **destroem os dados do usuário em silêncio**:

- Renomear uma propriedade de classe `@Serializable` sem `@SerialName("nome_antigo")`.
- Renomear constante de enum persistida sem `@SerialName` e sem migração de leitura.
  `Configuracoes` é lida por `deTextoArmazenado()`; enums novos seguem o mesmo padrão.
- Alterar chave de DataStore (`KEY_*`), nome de arquivo em disco (`commands.json`,
  `personal_dictionary.json`) ou chave JSON de `assets/emoji/emojis.json`.

Regra: **identifier é código; chave persistida é dado.** Renomeie à vontade o identificador, nunca o
dado. Há teste cobrindo o formato em `TesteDoCodificadorDeBackup`.

---

## 5. Tarefas: GitHub Issues é a fonte da verdade

Repositório: remote `origin` → `github.com/henriquersfischborn/text-expand-keyboard`.

1. **Toda tarefa começa numa Issue.** Se a Issue não existe, abra antes de codar — um parágrafo,
   o comportamento esperado, o que está errado hoje. Bug tem template em `.github/ISSUE_TEMPLATE/`.
2. **Escolha uma Issue por vez.** Não misture correção de bug com refatoração no mesmo branch.
3. **O que está pendente está na Issue, não em documento.** Não crie `TODO.md`, `NOTES.md`,
   `HANDOFF.md` nem "plano de ação" solto no repositório. Se a informação é para o futuro, ela é
   uma Issue.
4. **Feche a Issue com o commit** (`Closes #12` na descrição do PR).
5. Bugs descobertos de passagem: abra uma Issue, registre em `docs/BUGS.md` e **não** conserte
   fora do escopo do branch, a menos que seja regressão de uma mudança sua.

---

## 6. Branches e Git Worktree

O `main` é sempre instalável. Nada é commitado direto nele.

```bash
# 1. Issue primeiro (ex.: #12)
# 2. Worktree isolado, fora do diretório principal (evita dois agentes no mesmo working tree)
git fetch origin
git worktree add ../expansor-wt/12-lexico-duplicado -b fix/12-lexico-duplicado origin/main
cd ../expansor-wt/12-lexico-duplicado

# 3. Trabalhar, verificar (§7), commitar
# 4. PR para main; ao terminar, remover o worktree
git worktree remove ../expansor-wt/12-lexico-duplicado
```

Prefixos de branch: `feat/`, `fix/`, `docs/`, `refactor/`, `test/`, `chore/`, seguidos do número da
Issue e um slug curto em português sem acento.

Commit: Conventional Commits em português, imperativo, escopo entre parênteses.

```
fix(lexico): impede duplicata de palavra no dicionário pessoal

Fecha #12

Co-Authored-By: Claude Opus 5.6 <noreply@anthropic.com>
```

Worktree só quando houver trabalho simultâneo. Tarefa pequena e única pode usar branch simples.

---

## 7. Verificação obrigatória antes de concluir

```powershell
.\tools\verificar.ps1          # testes + contagem + testes instrumentados + APK + manifesto
.\tools\verificar.ps1 -Completo   # acrescenta assembleRelease (R8)
```

O script falha com saída diferente de zero quando: teste quebra, **a contagem de testes cai**
(indício de teste apagado), o APK não gera, ou o manifesto aponta para classe inexistente.
Equivalente manual, se preferir:

```bash
./gradlew testDebugUnitTest               # 357 testes JVM; precisa ser 0 falhas
./gradlew compileDebugAndroidTestKotlin   # testes instrumentados compilam (sem emulador)
./gradlew assembleDebug                   # APK debug
```

E, conforme o que mudou:

| Mudou | Rode também |
|---|---|
| `AndroidManifest.xml`, `res/xml/method.xml`, nome de classe de serviço/activity/application | **`connectedDebugAndroidTest`** (emulador) — build verde não valida nome de classe no manifesto |
| Recursos, tema, layout, textos visíveis | `assembleRelease` e os dois locales: `values/` (pt-BR) e `values-en/` |
| Dependência, versão de plugin, `build.gradle.kts` | `assembleRelease` (R8 pode quebrar só no release) |
| Regra de digitação, autocorreção, expansão | testes JVM relevantes **e** `connectedDebugAndroidTest` |
| Nada disso (só `core/` puro) | os três comandos acima bastam |

### O corretor: prove que ele continua funcionando, sempre

O corretor é a parte do produto que o dono mais sente e a que mais quebra em silêncio: ele não
"não compila", nem "não desenha" — ele simplesmente para de sugerir, e isso é indistinguível de um
teclado sem corretor. **Toda** tarefa que toque `core/suggest/**`, `core/lang/**`,
`core/typing/MotorDeDigitacao.kt`, `ime/SessaoDeEntradaAndroid.kt` ou a faixa de sugestões termina com
os testes de saúde verdes — não só os testes de unidade que descrevem a regra que você mudou:

```bash
./gradlew.bat testDebugUnitTest --tests "*TesteDeSaudeDoCorretor*"   # Windows
./gradlew testDebugUnitTest --tests "*TesteDeSaudeDoCorretor*"       # Linux/macOS
```

`TesteDeSaudeDoCorretor` (`app/src/test/.../suggest/`) roda contra os **assets de verdade** e cobra
as três promessas que, quando quebram, viram reclamação no aparelho:

| Promessa | Teste |
|---|---|
| nenhuma palavra do léxico é trocada (0 de 4000, nos dois idiomas) | `nenhuma palavra do lexico e autocorrigida` |
| digitar uma palavra real nunca deixa a faixa vazia (a partir da 3ª letra) | `digitar uma palavra do lexico sempre mostra alguma chip` |
| um erro de uma letra é corrigido ou oferecido em ≥ 90 % dos casos | `um erro de uma letra numa palavra comum e corrigido ou oferecido` |
| a previsão da próxima palavra acerta o seguidor mais provável | `a previsao acerta o seguidor mais provavel de cada palavra do corpus` |

Além disso, `TesteDoMotorDeDigitacao` guarda que **a palavra em composição continua chegando à faixa**
durante a digitação (BUG-008) — é o outro jeito de o corretor "desligar sozinho". Se algum desses
testes falhar, o corretor está quebrado, mesmo que toda a suíte de regras passe.

Número de testes não pode cair. Piso em `tools/verificar.ps1` (`-MinimoTestes`).

### Emulador

```bash
# subir (headless; 11 s nesta máquina com WHPX)
"$HOME/Android/sdk/emulator/emulator.exe" -avd ExpansorTest -no-window -no-audio -no-boot-anim &

# rodar os 22 testes de ponta a ponta no teclado real
./gradlew connectedDebugAndroidTest
```

**Com mais de um aparelho conectado, `connectedDebugAndroidTest` roda em todos.** Escolha o alvo:

```bash
ANDROID_SERIAL=emulator-5554 ./gradlew connectedDebugAndroidTest   # só o emulador
```

Ambiente validado: JDK 17, SDK 35, build-tools 35.0.0, AVD `ExpansorTest`
(API 35, `google_apis/x86_64`, WHPX) e um **Moto G47 físico** (Android 16, 1080x2400, 390 dpi)
ligado por ADB desde 24/12/2026 — ele é o aparelho do dono, e é nele que o dono valida.

Cuidados com o aparelho do dono, que é o telefone do dia a dia:

- instalar o APK de depuração **não** substitui o app dele (o `applicationId` debug tem sufixo
  `.debug`), mas o teste troca o teclado ativo;
- `TesteDePontaAPontaDoTeclado` guarda o teclado ativo em `@Before` e o devolve em `@After`. Um
  teste novo que troque o IME precisa fazer o mesmo;
- **vibração, som, TalkBack real e desempenho continuam sem medição** (BUG-002): o aparelho estar
  plugado não é o mesmo que estar validado. Não declare esses itens verificados.

### APK novo no celular do dono: a versão sobe sempre

**Toda** vez que um APK for instalado no Moto G47 — ou entregue para o dono instalar —, `versionCode`
e `versionName` sobem **antes** da instalação, mesmo que a mudança seja de uma linha:

| Antes | Depois |
|---|---|
| `versionCode = 2` | `versionCode = 3` |
| `versionName = "1.0.1"` | `versionName = "1.0.2"` |

- `versionCode` sempre +1. `versionName` incrementa o último número; suba o do meio só quando a
  mudança for grande o bastante para o dono querer notar.
- O número não é decorativo: o teclado o mostra na quinta posição da barra de ferramentas (onde era
  o microfone) e o aplicativo de gestão o mostra por extenso no fim das configurações. É o sinal que
  o dono usa para saber que o APK que está no aparelho é o que ele acabou de compilar.
- O Android aceita reinstalar o mesmo `versionCode` com a mesma assinatura — o problema não é a
  instalação falhar, é ficar sem como distinguir "atualizou" de "não atualizou".
- Versão nova sem APK instalado no aparelho não engana ninguém, mas também não ajuda: se você subiu
  a versão, instale ou diga ao dono que falta instalar.

### Por que a checagem de manifesto não é opcional

Nome de classe no manifesto é uma **string**: o compilador não valida. Renomear a classe e esquecer
o manifesto compila, empacota, passa nos 357 testes de JVM e gera os dois APKs — e o app morre no
aparelho com `ClassNotFoundException`. Já aconteceu (BUG-053).

```bash
"$HOME/Android/sdk/build-tools/35.0.0/aapt2" dump xmltree \
  app/build/outputs/apk/debug/app-debug.apk --file AndroidManifest.xml | grep -o 'com\.expansor\.keyboard[a.Za-z.]*'
```

`tools/verificar.ps1` faz isso para todas as classes. **Número de testes não pode cair** — se caiu,
algum teste foi perdido na mudança.

---

## 8. Documentação: o que atualizar, sempre

Toda mudança de código que altera comportamento, contrato, comando ou nome atualiza a doc na
**mesma** tarefa. PR com código e doc divergentes é PR incompleto.

| Mudou | Atualize |
|---|---|
| Camadas, fluxo, ciclo de vida, persistência | `docs/ARCHITECTURE.md` |
| Política de sugestão/autocorreção | `docs/AUTOCORRECTION.md` |
| Teclas, medidas, cores, gestos | `docs/KEYBOARD_DESIGN.md` |
| Permissão, dado coletado, uso de rede | `docs/PRIVACY.md` |
| Instalação, ADB, assinatura, solução de problemas | `docs/INSTALLATION.md` |
| O que o usuário final vê e faz | `docs/USER_GUIDE.md` |
| Dependência, biblioteca, dado de terceiro | `docs/THIRD_PARTY_LICENSES.md` e `README.md` |
| Bug encontrado ou corrigido | `docs/BUGS.md` (registro vivo) |
| Comando de build, versão de ferramenta | `README.md` |

### Bug corrigido: registro obrigatório e teste que o protege

Toda correção de bug faz **três** coisas, na mesma tarefa:

1. **Explica o mecanismo em `docs/BUGS.md`** — *por que* o defeito acontecia, com arquivo e linha.
   "Corrigido" sem o mecanismo não serve: sem entender a causa, a próxima refatoração reintroduz o
   bug. A pergunta a responder é sempre "o que no código tornava isso possível?", não "o que eu
   mudei".
2. **Cria um teste dedicado ao defeito**, e o teste tem de **falhar contra o código antigo**. Um
   teste que só passa do lado da correção não guarda nada. Onde ele mora depende do que exercita:
   regra pura → `app/src/test` (JVM, segundos); teclado/IME real → `app/src/androidTest`.
   O teste recebe o número do bug no KDoc e na mensagem da asserção.
3. **Aponta na tabela de `docs/BUGS.md` qual teste protege aquele bug** (coluna "Teste que protege").

**Só o dono do projeto declara um bug corrigido.** O agente registra o defeito, o mecanismo, a
correção e o teste, e deixa o status como *aguardando validação do dono*. Mover a linha para
"Corrigidos" é ato do dono, depois de usar o teclado no aparelho dele. Relatório de agente não é
validação.

Junto com o teste novo sobe o piso de `MinimoTestes` em `tools/verificar.ps1`: teste novo sem piso
novo é teste que alguém apaga sem ninguém notar.

### Histórico × estado atual

Todo documento em `docs/` começa com uma linha de estado:

- `ESTADO: VIVO — mantenha atualizado.` → reflete o código de hoje; atualizar é obrigatório.
- `ESTADO: HISTÓRICO — não atualizar.` → fotografia de um momento (relatório de auditoria, rodada
  de revisão, pesquisa). **Não edite o conteúdo**: se a conclusão envelheceu, registre o novo fato
  no documento vivo correspondente e, no histórico, no máximo acrescente uma nota no topo
  apontando para onde a verdade mora agora.

São históricos: `docs/AUDIT_REPORT.md`, `docs/TEST_REPORT.md`, `docs/PROGRESS.md`,
`docs/FINAL_REPORT.md`, `docs/ACCESSIBILITY_VALIDATION.md`, `docs/review/**`, `docs/research/**`.
A lista de bugs vivos e corrigidos fica em `docs/BUGS.md`, não nesses relatórios.

Números de teste, tamanho de APK e contagens citados em documento histórico podem estar
desatualizados por definição: a verdade é o comando de §7.

---

## 9. Concorrência: vários agentes ao mesmo tempo

Regra de ouro: **um arquivo tem um dono por vez.** Conflito de edição é o modo mais comum de perder
trabalho neste projeto (já aconteceu numa refatoração de ~96 arquivos).

- **Isole o espaço de trabalho.** Cada agente em seu `git worktree` (§6). Dois agentes no mesmo
  working tree se sobrescrevem sem erro visível.
- **Divida por diretório, não por arquivo.** Paralelize por pacote (`core/lang`, `ime/panels`,
  `ui/screens`), nunca dois agentes dentro do mesmo pacote.
- **Estabilize o contrato antes de paralelizar.** Se dois pacotes vão trocar nomes, escreva a tabela
  de nomes primeiro e distribua-a. Sem isso cada agente inventa um nome e o build acusa dezenas de
  divergências.
- **Não edite arquivo de outro agente para "consertar rápido".** Corrija no dono, ou peça a ele.
- **Nunca rode dois `./gradlew` no mesmo projeto ao mesmo tempo** — o lock do Gradle serializa e um
  dos dois falha com mensagem confusa. Em worktrees separados, use `--project-cache-dir` distinto se
  precisar de build simultâneo.
- **Estado intermediário é esperado e proibido de commitar.** Durante refatoração paralela o
  repositório não compila por alguns minutos. Commit só com §7 verde.
- **Arquivos de contrato** (`Arquitetura` de pastas, `build.gradle.kts`, `AGENTS.md`, manifesto,
  `res/values*`) têm um dono único por tarefa: são os que mais conflitam.

---

## 10. Convenções de código

- **Identificadores em português**, ASCII puro (`Configuracoes`, não `Configurações`).
  Exceção obrigatória: nomes de API da plataforma e de bibliotecas (`onCreateInputView`, `Paint`,
  `Modifier`, `copy`, `value`) permanecem em inglês. Na dúvida entre nosso e da plataforma, **não
  renomeie**.
- **Comentários e KDoc em português**, explicando *por que assim e não de outro jeito*. Não
  narre o óbvio.
- **Imutabilidade por padrão**: `val`, `data class` + `copy`. `var` só com estado que muda de fato.
- **Nulabilidade explícita**: proibido `!!`. Use `?: return`, `?.`, `requireNotNull` com mensagem.
- **`sealed` + `when` exaustivo**: sem `else` que desliga a checagem do compilador.
- **Interface pequena e injetada**: dependência por construtor, não por singleton oculto.
- **Nada de campo novo em `AppContainer`** sem justificar: ele é o único lugar com estado de processo.
- Teste de JVM cobre regra de `core/`; teste instrumentado cobre o teclado real. Um bug de regra sem
  teste que o reproduza não está corrigido.

---

## 11. Antes de dizer "pronto"

1. `.\tools\verificar.ps1` verde (ou os três comandos de §7, com a contagem de testes intacta).
2. Nenhuma regra de §3 ou §4 foi violada (sem `android` em `core/`, sem chave persistida trocada).
3. Atualizei a documentação de §8 afetada pela mudança.
4. Bug novo ou corrigido está em `docs/BUGS.md` e na Issue correspondente.
5. Nenhum `TODO`, `FIXME`, arquivo temporário (`*.orig`, `*.rej`, `build_log.txt`) ou código morto
   deixado para trás.
6. O commit não mexe em `local.properties`, keystore, `tools/data-src/` nem em arquivo de outro
   agente.
7. Se a tarefa tocou o corretor (sugestões, dicionários, digitação), **`TesteDeSaudeDoCorretor`
   rodou e passou** (§7) — é a prova de que ele continua sugerindo, corrigindo e prevendo.
