#Requires -Version 5.1
<#
.SYNOPSIS
    Verificação obrigatória antes de concluir qualquer tarefa (AGENTS.md §7).

.DESCRIPTION
    Roda os passos que o repositório exige e falha com código de saída != 0 quando algo está fora
    do lugar. Pensa nos três erros que já aconteceram de verdade neste projeto:

      1. build que passa mas teste que quebrou           -> roda testDebugUnitTest;
      2. teste apagado "sem querer" durante refatoração  -> compara a contagem com o mínimo;
      3. classe renomeada e manifesto esquecido           -> confere o nome no APK.

    Uso:
        .\tools\verificar.ps1                  # testes + testes instrumentados + APK debug
        .\tools\verificar.ps1 -Completo        # inclui assembleRelease (mudou manifesto/dependência)
        .\tools\verificar.ps1 -MinimoTestes 364

.PARAMETER MinimoTestes
    Contagem mínima de testes JVM. Padrão 364. A contagem não pode cair: se cair, algum teste foi
    perdido na mudança.
#>
param(
    [switch]$Completo,
    [int]$MinimoTestes = 364
)

$ErrorActionPreference = 'Stop'
$raiz = Split-Path -Parent $PSScriptRoot
Set-Location $raiz

$gradlew = if (Test-Path (Join-Path $raiz 'gradlew.bat')) { '.\gradlew.bat' } else { './gradlew' }
$falhas = New-Object System.Collections.Generic.List[string]

function Step([string]$Titulo, [scriptblock]$Acao) {
    Write-Host ""
    Write-Host "== $Titulo ==" -ForegroundColor Cyan
    & $Acao
}

function Invoke-Gradle([string]$Tarefa) {
    & cmd /c "$gradlew $Tarefa --console=plain" 2>&1 | Out-String | Write-Host
    return $LASTEXITCODE -eq 0
}

# 1. Testes de JVM ------------------------------------------------------------------------------
$script:testesOk = $false
Step 'Testes de JVM (testDebugUnitTest)' {
    $script:testesOk = Invoke-Gradle 'testDebugUnitTest'
    if (-not $script:testesOk) { $falhas.Add('testDebugUnitTest falhou') }
}

# 2. Contagem de testes -------------------------------------------------------------------------
if ($script:testesOk) {
    Step 'Contagem de testes' {
        $resultados = Get-ChildItem 'app/build/test-results/testDebugUnitTest' -Filter *.xml -ErrorAction SilentlyContinue
        if (-not $resultados) {
            $falhas.Add('nenhum resultado de teste encontrado')
            return
        }
        $total = 0; $ruins = 0
        foreach ($r in $resultados) {
            [xml]$x = Get-Content $r.FullName
            $total += [int]$x.testsuite.tests
            $ruins += [int]$x.testsuite.failures + [int]$x.testsuite.errors
        }
        Write-Host "testes=$total falhas=$ruins minimo=$MinimoTestes"
        if ($ruins -gt 0) { $falhas.Add("$ruins teste(s) com falha") }
        if ($total -lt $MinimoTestes) {
            $falhas.Add("contagem de testes caiu: $total < $MinimoTestes (teste apagado?)")
        }
    }
}

# 3. Testes instrumentados compilam --------------------------------------------------------------
Step 'Testes instrumentados compilam (compileDebugAndroidTestKotlin)' {
    if (-not (Invoke-Gradle 'compileDebugAndroidTestKotlin')) {
        $falhas.Add('compileDebugAndroidTestKotlin falhou')
    }
}

# 4. APK debug -----------------------------------------------------------------------------------
$apkDebug = 'app/build/outputs/apk/debug/app-debug.apk'
Step 'APK debug (assembleDebug)' {
    if (Invoke-Gradle 'assembleDebug') {
        $script:apkDebugAtualizado = Test-Path $apkDebug
    } else {
        $falhas.Add('assembleDebug falhou')
    }
}

# 5. Classes citadas no manifesto do APK ----------------------------------------------------------
# Um nome de classe no manifesto e apenas uma string: o build NAO valida. Renomear a classe e
# esquecer o manifesto compila, empacota e quebra no aparelho com ClassNotFoundException.
Step 'Manifesto do APK aponta para classes existentes' {
    if (-not (Test-Path $apkDebug)) { $falhas.Add('APK debug ausente'); return }

    $aapt = Get-ChildItem "$env:USERPROFILE\Android\sdk\build-tools\*\aapt2.exe" -ErrorAction SilentlyContinue |
        Sort-Object FullName | Select-Object -Last 1
    if (-not $aapt) {
        Write-Host 'aapt2 nao encontrado; passo ignorado (instale build-tools)' -ForegroundColor Yellow
        return
    }
    $dump = & $aapt.FullName dump xmltree $apkDebug --file AndroidManifest.xml 2>&1 | Out-String

    # Só `android:name` de elementos que carregam classe é nome de classe. O mesmo manifesto também
    # traz o `package` (com o sufixo .debug), a autoridade do FileProvider e nomes de permissão, e
    # todos começam com o nome do app: procurar o prefixo no dump inteiro acusa classe inexistente
    # para strings que nunca foram classe.
    $elementosComClasse = @('application', 'activity', 'activity-alias', 'service', 'receiver',
        'provider', 'instrumentation')
    $classes = @()
    $elemento = ''
    foreach ($linha in ($dump -split "\r?\n")) {
        if ($linha -match '^\s*E:\s+([A-Za-z0-9_.-]+)') {
            $elemento = $Matches[1]
            continue
        }
        if ($elemento -notin $elementosComClasse) { continue }
        if ($linha -match ':name\([^)]*\)="(com\.expansor\.keyboard[^"]*)"') { $classes += $Matches[1] }
    }
    $classes = $classes | Sort-Object -Unique

    if (-not $classes) { $falhas.Add('nenhuma classe do app encontrada no manifesto do APK') }

    foreach ($full in $classes) {
        $curto = ($full -split '\.')[-1]
        $achou = Get-ChildItem 'app/src' -Recurse -Filter "$curto.kt" -ErrorAction SilentlyContinue
        if (-not $achou) {
            $falhas.Add("manifesto cita $full, mas $curto.kt nao existe em app/src")
        } else {
            Write-Host "ok: $full"
        }
    }
}

# 6. Release opcional ----------------------------------------------------------------------------
if ($Completo) {
    Step 'APK release (assembleRelease — R8)' {
        if (-not (Invoke-Gradle 'assembleRelease')) { $falhas.Add('assembleRelease falhou') }
    }
}

# 7. Sujeira deixada para tras -------------------------------------------------------------------
Step 'Arquivos temporarios e marcadores' {
    $sujeira = Get-ChildItem -Recurse -File -Include *.orig, *.rej, build_log.txt, test_log.txt -ErrorAction SilentlyContinue |
        Where-Object { $_.FullName -notmatch '\\build\\|\\.gradle\\' }
    if ($sujeira) {
        $nomes = ($sujeira | ForEach-Object { $_.FullName.Replace($raiz + '\', '') }) -join ', '
        $falhas.Add("arquivos temporarios: $nomes")
    }
    $marcadores = Select-String -Path 'app/src/**/*.kt' -Pattern '\b(TODO|FIXME)\b' -ErrorAction SilentlyContinue
    if ($marcadores) {
        Write-Host "$($marcadores.Count) marcador(es) TODO/FIXME no codigo (revisar se foi intencional)" -ForegroundColor Yellow
    }
}

# Resultado --------------------------------------------------------------------------------------
Write-Host ''
if ($falhas.Count -eq 0) {
    Write-Host 'VERIFICACAO OK - pode concluir a tarefa.' -ForegroundColor Green
    exit 0
}

Write-Host 'VERIFICACAO FALHOU:' -ForegroundColor Red
foreach ($f in $falhas) { Write-Host "  - $f" -ForegroundColor Red }
Write-Host ''
Write-Host 'Nao declare a tarefa concluida. Corrija, ou registre o motivo em docs/BUGS.md.' -ForegroundColor Yellow
exit 1
