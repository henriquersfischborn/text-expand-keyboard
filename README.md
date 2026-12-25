# Expansor — teclado Android com expansão de texto

Teclado (IME) nativo para Android, escrito em Kotlin, com um sistema de **expansão de texto**:
digite `/bomdia` e a frase inteira aparece, com variáveis (`{{nome}}`, `{{data}}`), confirmação
opcional e um app administrativo para criar, editar, favoritar e testar comandos.

* **Sem serviço de acessibilidade.** É um `InputMethodService` de verdade — o mesmo tipo de app
  que o Gboard. Não pede acessibilidade, não lê a tela, não usa automação.
* **Offline e privado.** Sem conta, sem backend, sem nuvem, sem chave de API. O app **não declara
  a permissão `INTERNET`**. Não existe histórico de digitação; o que persiste é a lista
  de comandos, as configurações, o dicionário pessoal e os pares de palavras que ensinam a prever a
  próxima frase do dono (sem a frase, sem data, sem o app de origem).
* **pt-BR + inglês.** Layout, dicionário de 46 mil palavras por idioma, bigramas de próxima
  palavra, sugestões bilíngues com portão de idioma.
* **Feito para o Android 15 / Moto G47**, `minSdk 26` (Android 8), `compileSdk 35`.

Estado atual: **funcional e verificado no emulador** (API 35). O roteiro de validação em aparelho
real está em [`docs/INSTALLATION.md`](docs/INSTALLATION.md) e os resultados em
[`docs/TEST_REPORT.md`](docs/TEST_REPORT.md).

---

## O que ele faz

**Teclado**
- QWERTY pt-BR com linha de números, teclas de função, duas páginas de símbolos, teclado numérico,
  emoji, acentos e caracteres especiais por toque longo, backspace com repetição, mover o cursor
  arrastando a barra de espaço, troca de idioma pelo toque longo na barra de espaço.
- Desenhado com `Canvas` (uma única View para todas as teclas), com `ExploreByTouchHelper`
  publicando um nó de acessibilidade por tecla: TalkBack funciona e os testes de UI conseguem
  tocar em "Tecla b".
- Histórico de correção: ⌫ desfaz a última autocorreção.

**Expansão de texto**
- Gatilhos com prefixo configurável (`/` por padrão), nome, descrição, corpo com variáveis.
- Variáveis nomeadas com valor padrão (`{{nome=Henrique}}`) e variáveis embutidas
  (`{{data}}`, `{{hora}}`, `{{data_hora}}`, `{{ano}}`, `{{dia_semana}}`, `{{saudacao}}`).
- Confirmação por chip antes de expandir (padrão) ou expansão automática.
- Formulário de variáveis **dentro da janela do teclado** (nunca uma Activity, nunca vazando para o
  app de destino).
- Dados sensíveis protegidos: em campo de senha nada é sugerido, corrigido, aprendido ou expandido.

**Sugestões e autocorreção**
- Motor local (trie + bigramas) com política conservadora: palavra conhecida nunca é corrigida.
- Níveis desligada/moderada/agressiva, previsão de próxima palavra, dicionário pessoal,
  aprendizado por recusa de correção.
- **Completude do prefixo** (`descul` → `desculpa`) e **frases pessoais** (`oi b` → `bom`): o teclado
  aprende as sequências que o dono escreve, no aparelho, e continua a frase que ele começou.
- `TesteDeSaudeDoCorretor` roda sobre os assets reais e cobra que o corretor sempre sugira: é a
  verificação obrigatória de toda tarefa que toca sugestão, dicionário ou digitação.
- Corretor ortográfico do sistema como **suplemento opcional** (assíncrono, com timeout).

**App administrativo** (Compose/Material 3)
- Início com status real do teclado (habilitado/selecionado), lista de comandos com busca sem
  acento, favoritos, criar/editar/duplicar/apagar/ativar/desativar/testar, editor de variáveis com
  prévia, dicionário pessoal, configurações completas, backup/restauração por arquivo (SAF).
- Onboarding com o estado real do IME e botão que abre a tela do sistema para habilitar.

---

## Compilar e instalar

Requisitos: **JDK 17** e **Android SDK com a plataforma 35** (build-tools 34 ou 35). Não precisa de
Android Studio nem de NDK — não há código nativo.

```bash
# APK de depuração
./gradlew assembleDebug          # Windows: .\gradlew.bat assembleDebug

# testes unitários (JVM, sem emulador)
./gradlew testDebugUnitTest

# instalar no aparelho conectado
adb install -r app/build/outputs/apk/debug/app-debug.apk
adb shell ime enable  com.expansor.keyboard.debug/com.expansor.keyboard.ime.TecladoExpansor
adb shell ime set     com.expansor.keyboard.debug/com.expansor.keyboard.ime.TecladoExpansor
```

O passo a passo completo (celular, emulador, depuração sem fio, assinatura do release, o que fazer
quando o teclado "desaparece" depois de atualizar) está em
[`docs/INSTALLATION.md`](docs/INSTALLATION.md).

> Depois de instalar/atualizar, o Android costuma voltar para o teclado anterior: a instalação mata
> o processo do IME. Rode `ime set` de novo (ou escolha o Expansor na barra de espaço/na
> configuração de teclado).

---

## Estrutura do projeto

```
app/src/main/java/com/expansor/keyboard/
├── ime/                  ← o teclado (InputMethodService)
│   ├── TecladoExpansor.kt        serviço, ciclo de vida, despacho de teclas
│   ├── keyboard/             desenho das teclas, layouts, tema, ícones
│   └── panels/               emoji, comandos, área de transferência, formulário de variáveis
├── core/                 ← regras puras, testáveis na JVM
│   ├── expansion/            parser de variáveis, gatilhos, matcher
│   ├── input/                perfil do campo (senha, numérico, aprendizado…)
│   ├── lang/                 léxico, trie, bigramas, detector de idioma
│   ├── suggest/              sugestões, política de autocorreção, corretor do sistema
│   ├── typing/               máquina de estados da digitação (composição, commit, desfazer)
│   ├── store/                comandos (JSON atômico), configurações (DataStore), dicionário
│   └── backup/               exportar/importar com validação
├── ui/                   ← app administrativo (Compose)
└── FabricasDeMotores.kt  ← liga léxico + sugestão + autocorreção + spell checker

app/src/main/assets/      ← léxico pt-BR/en, bigramas, catálogo de emojis (offline)
app/src/test/             ← testes unitários (JVM)
app/src/androidTest/      ← testes de ponta a ponta com UiAutomator (teclado real)
tools/                    ← geradores dos assets (PowerShell puro, determinístico)
docs/                     ← documentação e relatórios de pesquisa
```

---

## Testes

```bash
./gradlew testDebugUnitTest        # 357 testes de JVM
./gradlew assembleDebugAndroidTest # compila os testes de dispositivo
adb shell am instrument -w -e class com.expansor.keyboard.e2e.TesteDePontaAPontaDoTeclado \
  com.expansor.keyboard.debug.test/androidx.test.runner.AndroidJUnitRunner
```

O teste de ponta a ponta digita de verdade no teclado instalado e lê o `EditText` de uma Activity
de teste. Resultados, o que passou, o que não pôde ser executado e por quê:
[`docs/TEST_REPORT.md`](docs/TEST_REPORT.md).

---

## Documentação

| Documento | Conteúdo |
|---|---|
| [`docs/ARCHITECTURE.md`](docs/ARCHITECTURE.md) | como o teclado é construído, decisões e por quês |
| [`docs/KEYBOARD_DESIGN.md`](docs/KEYBOARD_DESIGN.md) | grade, métricas, cores, ícones, interação |
| [`docs/AUTOCORRECTION.md`](docs/AUTOCORRECTION.md) | política de sugestão e autocorreção |
| [`docs/RESEARCH.md`](docs/RESEARCH.md) | pesquisa: código aberto, plataforma Android, Google, design |
| [`docs/PRIVACY.md`](docs/PRIVACY.md) | o que é coletado (nada) e o que fica no aparelho |
| [`docs/INSTALLATION.md`](docs/INSTALLATION.md) | instalação, atualização, solução de problemas |
| [`docs/USER_GUIDE.md`](docs/USER_GUIDE.md) | manual do usuário |
| [`docs/PERFORMANCE.md`](docs/PERFORMANCE.md) | números medidos: APK, memória, latência |
| [`docs/TEST_REPORT.md`](docs/TEST_REPORT.md) | relatório de testes |
| [`docs/ACCESSIBILITY_VALIDATION.md`](docs/ACCESSIBILITY_VALIDATION.md) | acessibilidade e independência de serviço de acessibilidade |
| [`docs/AUDIT_REPORT.md`](docs/AUDIT_REPORT.md) | auditoria técnica independente |
| [`docs/FINAL_REPORT.md`](docs/FINAL_REPORT.md) | relatório final da entrega (o que foi feito, testado e o que falta validar) |
| [`docs/THIRD_PARTY_LICENSES.md`](docs/THIRD_PARTY_LICENSES.md) | licenças de dados e bibliotecas |

---

## Licenças

Código próprio. Bibliotecas: AndroidX/JetBrains (Apache 2.0). Dados linguísticos: FrequencyWords
(MIT / CC BY-SA 4.0), dicionários do AOSP (Apache 2.0) e Tatoeba (CC BY 2.0 FR). Detalhes e texto
de atribuição em [`docs/THIRD_PARTY_LICENSES.md`](docs/THIRD_PARTY_LICENSES.md).
