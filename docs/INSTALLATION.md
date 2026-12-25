# Guia de instalação no seu celular

Escrito para o seu ambiente: Windows 11, VS Code, Java 17 e o Android SDK **já instalados** em
`C:\Users\Micro\Android\sdk`. Nada aqui instala programas novos: tudo usa o que já está na máquina.

O aplicativo se chama **Expansor** e o identificador do pacote é:

| Build | applicationId | Onde instalar |
|---|---|---|
| Depuração | `com.expansor.keyboard.debug` | testes e uso pessoal durante o desenvolvimento |
| Release | `com.expansor.keyboard` | uso diário, com assinatura própria |

> **Atenção:** se o APK antigo do projeto anterior (`br.dev.expansor`) ainda estiver no celular,
> desinstale-o antes. Ele aparece com o mesmo nome ("Expansor") no menu de teclados e é de outro
> aplicativo, com outra assinatura.

---

## Método 1 — Instalar o APK direto (mais rápido)

1. **Onde está o APK.** Depois de compilar:
   - depuração: `app\build\outputs\apk\debug\app-debug.apk`
   - release: `app\build\outputs\apk\release\app-release.apk`
2. **Transferir para o celular.** Qualquer um destes:
   - cabo USB em modo "Transferência de arquivos" e copiar o `.apk` para `Download`;
   - ou pelo WhatsApp/Telegram para você mesmo;
   - ou por `adb push` (método 3).
3. **Autorizar a instalação.** Ao abrir o arquivo, o Android avisa que "apps de fontes
   desconhecidas" estão bloqueados. Toque em **Configurações** no aviso e permita para o app que
   está abrindo o arquivo (Arquivos/Drive/WhatsApp). O caminho manual é
   **Configurações → Apps → Acesso especial → Instalar apps desconhecidos**.
4. **Instalar.** Toque em **Instalar**. Se aparecer "app não instalado" com um app antigo do
   Expansor instalado, desinstale o antigo primeiro (assinaturas diferentes não se substituem).
5. **Habilitar o teclado.** Abra o **Expansor** pelo ícone. Na tela inicial toque em
   **Habilitar teclado** → isso abre *Configurações → Sistema → Idiomas e entrada → Teclados na
   tela*. Ligue **Expansor**.
6. **Selecionar como padrão.** Volte ao Expansor e toque em **Escolher teclado**. No seletor que
   aparece na parte de baixo da tela, escolha **Expansor**.
   - Alternativa pelo sistema: toque no ícone de teclado na barra de navegação (enquanto um campo
     de texto está ativo) e escolha Expansor.
7. **Cadastrar o primeiro comando.** No app: **Comandos → +**. Preencha:
   - **Comando:** `bomdia`
   - **Nome:** Bom dia
   - **Texto:** `Bom dia, {{nome}}! Tudo bem?`
   Salve. (O `{{nome}}` será perguntado na hora de usar.)
8. **Testar.** Abra o WhatsApp (ou qualquer campo de texto), digite `/bomdia`. Acima do teclado
   aparece **Expandir /bomdia**; toque, preencha o nome e toque em **Inserir texto**.
9. **Voltar ao teclado anterior.** Repita o passo 6 e escolha o teclado antigo. O Expansor continua
   instalado, apenas desligado.

---

## Método 2 — Compilar pelo terminal do VS Code

Abra a pasta `C:\Users\Micro\Desktop\playground\text-copy` no VS Code e use o terminal integrado
(PowerShell). O wrapper do Gradle já está no projeto:

```powershell
# compilar o APK de depuração
.\gradlew.bat assembleDebug

# compilar o APK de release (assinado; ver "Assinatura" abaixo)
.\gradlew.bat assembleRelease

# rodar os testes unitários (JVM, sem emulador)
.\gradlew.bat testDebugUnitTest

# instalar direto no celular conectado por USB
.\gradlew.bat installDebug
```

O APK sai em `app\build\outputs\apk\debug\app-debug.apk`.

Se o Gradle reclamar do Java, aponte explicitamente o JDK 17 que já existe:

```powershell
$env:JAVA_HOME = "C:\Users\Micro\Android\jdk"
.\gradlew.bat assembleDebug
```

O caminho do SDK está em `local.properties` (`sdk.dir=C\:\\Users\\Micro\\Android\\sdk`) — esse
arquivo é específico da máquina e não deve ir para o controle de versão.

### Assinatura do release (opcional, uma vez)

O `app/build.gradle.kts` procura a assinatura **fora do repositório**, em
`%USERPROFILE%\.expansor\release-keystore.properties`. Sem esse arquivo, o release é assinado com a
chave de depuração (instalável, mas não ideal para distribuir). Para criar a sua:

```powershell
# 1. gerar o keystore (uma vez só; guarde a senha!)
& "C:\Users\Micro\Android\jdk\bin\keytool.exe" -genkeypair -v `
  -keystore "$env:USERPROFILE\.expansor\release.jks" `
  -alias expansor -keyalg RSA -keysize 2048 -validity 10000 `
  -dname "CN=Expansor, O=Expansor, C=BR"

# 2. criar o arquivo de propriedades que o Gradle lê
@"
storeFile=C:/Users/Micro/.expansor/release.jks
storePassword=SUA_SENHA
keyAlias=expansor
keyPassword=SUA_SENHA
"@ | Set-Content "$env:USERPROFILE\.expansor\release-keystore.properties"
```

Nunca coloque o `.jks` nem as senhas dentro da pasta do projeto.

---

## Método 3 — ADB (celular conectado por USB)

O `adb` já está em `C:\Users\Micro\Android\sdk\platform-tools\adb.exe`. Se quiser digitar só `adb`,
adicione essa pasta ao PATH (opcional; nada é alterado permanentemente se você usar o caminho
completo).

```powershell
# 1. conferir o aparelho (autorize a depuração USB na tela do celular)
& "$env:ANDROID_HOME\platform-tools\adb.exe" devices

# 2. instalar (ou atualizar preservando dados)
& "$env:ANDROID_HOME\platform-tools\adb.exe" install -r app\build\outputs\apk\debug\app-debug.apk

# 3. habilitar e selecionar o teclado por linha de comando
& "$env:ANDROID_HOME\platform-tools\adb.exe" shell ime enable com.expansor.keyboard.debug/com.expansor.keyboard.ime.TecladoExpansor
& "$env:ANDROID_HOME\platform-tools\adb.exe" shell ime set    com.expansor.keyboard.debug/com.expansor.keyboard.ime.TecladoExpansor

# 4. conferir qual teclado está ativo
& "$env:ANDROID_HOME\platform-tools\adb.exe" shell settings get secure default_input_method
& "$env:ANDROID_HOME\platform-tools\adb.exe" shell ime list -s
```

Observações reais medidas no emulador:

- use o **nome completo** do componente (`pacote/classe`), não a forma curta com `/.classe`;
- logo após instalar, o sistema pode ainda não ter registrado o teclado: aguarde alguns segundos ou
  abra o app Expansor uma vez e repita o `ime enable`;
- `ime set` funciona sem acessibilidade e sem root.

### Logs para investigar problemas

```powershell
# tudo que o app escreveu, filtrando pelo processo
& "$env:ANDROID_HOME\platform-tools\adb.exe" logcat -d | Select-String "com.expansor.keyboard"

# erros de exceção
& "$env:ANDROID_HOME\platform-tools\adb.exe" logcat -d *:E | Select-String "AndroidRuntime"

# limpar e acompanhar ao vivo
& "$env:ANDROID_HOME\platform-tools\adb.exe" logcat -c
& "$env:ANDROID_HOME\platform-tools\adb.exe" logcat -s TecladoExpansor
```

---

## Método 4 — Emulador

Já existe um AVD configurado nesta máquina (`ExpansorTest`, Android 15, x86_64):

```powershell
# iniciar (em segundo plano, sem janela)
Start-Process "$env:ANDROID_HOME\emulator\emulator.exe" -ArgumentList "-avd","ExpansorTest"
# ou, para ver a tela:
& "$env:ANDROID_HOME\emulator\emulator.exe" -avd ExpansorTest

# instalar e selecionar o teclado
.\gradlew.bat installDebug
& "$env:ANDROID_HOME\platform-tools\adb.exe" shell ime enable com.expansor.keyboard.debug/com.expansor.keyboard.ime.TecladoExpansor
& "$env:ANDROID_HOME\platform-tools\adb.exe" shell ime set    com.expansor.keyboard.debug/com.expansor.keyboard.ime.TecladoExpansor

# abrir a tela de teste (só existe no build de depuração)
& "$env:ANDROID_HOME\platform-tools\adb.exe" shell am start -n com.expansor.keyboard.debug/com.expansor.keyboard.debug.AtividadeDeTesteDeDigitacao
```

Se algum dia for necessário criar outro AVD, o procedimento (sem executar agora) é instalar uma
imagem de sistema pelo `sdkmanager` e rodar `avdmanager create avd`. Isso **não** foi feito aqui
porque o ambiente já tinha um emulador pronto.

---

## Método 5 — Depuração sem fio (Android 11+)

O Moto G47 suporta "Depuração sem fio" (Android 11 ou superior):

1. No celular: **Configurações → Sistema → Opções do desenvolvedor → Depuração sem fio**.
2. Toque em **Emparelhar dispositivo com código** e anote o IP, a porta e o código de 6 dígitos.
3. No PC:

```powershell
& "$env:ANDROID_HOME\platform-tools\adb.exe" pair 192.168.0.10:37000   # cole o IP:porta da tela
# digite o código de 6 dígitos quando pedir

& "$env:ANDROID_HOME\platform-tools\adb.exe" connect 192.168.0.10:5555  # a porta de conexão da mesma tela
& "$env:ANDROID_HOME\platform-tools\adb.exe" devices
```

A partir daí, `install`, `logcat` e `ime` funcionam como no cabo.

---

## Atualizações futuras (sem perder comandos nem configurações)

1. Altere o código.
2. Compile de novo: `.\gradlew.bat assembleDebug` (ou `assembleRelease`).
3. Instale **por cima** com `adb install -r caminho-do-apk` (ou abrindo o APK no celular).
   - Atualizar por cima preserva `commands.json`, `personal_dictionary.json` e as preferências,
     porque os dados ficam no armazenamento privado do app e o `install -r` não os apaga.
   - **Não** use "Desinstalar" antes: isso apaga os dados.
4. Mantenha **a mesma assinatura** e o **mesmo applicationId**. Se você trocar a chave de
   assinatura, o Android recusa a atualização ("assinaturas incompatíveis") e será preciso
   desinstalar — perdendo os dados, a menos que tenha exportado um backup.
5. Faça backup antes de mudanças grandes: **Expansor → Backup → Exportar**. O arquivo gerado
   contém comandos, textos, variáveis, configurações e dicionário pessoal.
6. **Suba a versão antes de instalar — sempre.** Em `app/build.gradle.kts`, `versionCode` +1 e
   `versionName` com o último número +1 (1.0.1 → 1.0.2). O teclado mostra o `versionName` na quinta
   posição da barra de ferramentas e as configurações mostram o nome completo; é assim que se
   confere, na tela do celular, que o APK instalado é o que acabou de sair do forno. Sem número
   novo não há como distinguir "atualizou" de "não atualizou". A regra está em `AGENTS.md` §7.

### Se o teclado "desaparecer" depois de atualizar

O Android volta ao teclado anterior quando o app do teclado é desinstalado. Depois de uma
atualização normal isso não acontece; se acontecer, basta reabrir o app Expansor e tocar em
**Escolher teclado**.

### Entrada fantasma no seletor de teclados

Se o seletor (o ícone de teclado na barra de navegação) mostrar um teclado que **não aparece** em
*Configurações → Teclados na tela → Gerenciar teclados*, quase sempre é uma entrada órfã de uma
versão anterior: o componente foi renomeado e o Android guardou o nome velho na configuração
`enabled_input_methods`. O componente não resolve, então o sistema não o lista nas configurações,
mas o seletor ainda tenta exibi-lo.

```bash
# ver as entradas, uma por linha
adb shell settings get secure enabled_input_methods | tr ':' '\n' | sed 's/;.*//'

# remover a entrada órfã (use o nome exato que apareceu na lista)
adb shell ime disable 'com.expansor.keyboard/.ime.ExpansorIme'

# garantir que o teclado atual é o certo
adb shell ime set 'com.expansor.keyboard/.ime.TecladoExpansor'
```

Note o formato: o `ime` do Android só aceita o nome abreviado com barra
(`pacote/.Classe`); a forma expandida (`pacote/pacote.Classe`) é recusada com
*"Unknown input method"*. Ver BUG-054 em [`BUGS.md`](BUGS.md).

---

## Emulador versus celular real

Tudo neste repositório foi validado em **emulador Android 15 (x86_64)**. No Moto G47 ainda falta
confirmar, no aparelho:

- o teclado continuar ativo depois que o sistema encerra o processo do app em segundo plano;
- a altura visual do teclado na tela real (o preset "Médio" foi calibrado pelas suas capturas).

O roteiro de validação está em `docs/ACCESSIBILITY_VALIDATION.md`.
