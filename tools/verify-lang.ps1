#Requires -Version 5.1
<#
.SYNOPSIS
    Compiles and runs the D-LEX word-engine tests without Gradle.

.DESCRIPTION
    The lexicon engine only depends on Kotlin, coroutines and the Android *stubs*, so it can be
    compiled and exercised on the JVM even while the rest of the app does not build (for example
    while another agent is editing a screen). This script uses the very jars Gradle already
    downloaded into ~/.gradle/caches — it installs nothing.

    It compiles:
        app/src/main/java/com/expansor/keyboard/core/lang/*.kt   (the engine)
        app/src/main/java/com/expansor/keyboard/core/model/Settings.kt
        app/src/main/java/com/expansor/keyboard/core/store/AtomicFiles.kt
        app/src/main/java/com/expansor/keyboard/core/store/PersonalDictionaryRepository.kt
        app/src/test/java/com/expansor/keyboard/lang/*.kt        (the tests)
    and runs the JUnit classes it finds there.

.EXAMPLE
    powershell -NoProfile -ExecutionPolicy Bypass -File tools\verify-lang.ps1
#>
[CmdletBinding()]
param(
    [string]$JavaHome = 'C:\Users\Micro\Android\jdk',
    [string]$SdkPlatform = 'C:\Users\Micro\Android\sdk\platforms\android-35\android.jar',
    [string]$BuildDir,
    # Run only these test classes (short names, e.g. LexiconBenchmarkTest). Default: all.
    [string[]]$Only
)

$ErrorActionPreference = 'Stop'
Set-StrictMode -Version Latest

$root = Split-Path -Parent $PSScriptRoot
if (-not $BuildDir -or $BuildDir.Length -eq 0) { $BuildDir = Join-Path $env:TEMP 'dlex-verify' }
$cache = Join-Path $HOME '.gradle\caches\modules-2\files-2.1'

if (-not (Test-Path -LiteralPath $SdkPlatform)) {
    throw "android.jar not found: $SdkPlatform"
}

function Find-Jar {
    param([string]$Path, [string]$Filter)
    if (-not (Test-Path -LiteralPath $Path)) { return $null }
    $found = Get-ChildItem -LiteralPath $Path -Recurse -Filter $Filter -File -ErrorAction SilentlyContinue |
        Where-Object { $_.Name -notlike '*sources*' } |
        Select-Object -First 1
    if ($null -eq $found) { return $null }
    return $found.FullName
}

$jarPatterns = @(
    @{ Path = Join-Path $cache 'org.jetbrains.kotlin\kotlin-compiler-embeddable'; Filter = 'kotlin-compiler-embeddable-*.jar' },
    @{ Path = Join-Path $cache 'org.jetbrains.kotlin\kotlin-serialization-compiler-plugin-embeddable'; Filter = '*-embeddable-*.jar' },
    @{ Path = Join-Path $cache 'org.jetbrains.kotlin\kotlin-stdlib'; Filter = 'kotlin-stdlib-2.0.21.jar' },
    @{ Path = Join-Path $cache 'org.jetbrains.kotlinx\kotlinx-coroutines-core-jvm'; Filter = 'kotlinx-coroutines-core-jvm-1.9.0.jar' },
    @{ Path = Join-Path $cache 'org.jetbrains.kotlinx\kotlinx-coroutines-test-jvm'; Filter = 'kotlinx-coroutines-test-jvm-1.9.0.jar' },
    @{ Path = Join-Path $cache 'org.jetbrains.kotlinx\kotlinx-serialization-core-jvm'; Filter = 'kotlinx-serialization-core-jvm-1.7.3.jar' },
    @{ Path = Join-Path $cache 'org.jetbrains.kotlinx\kotlinx-serialization-json-jvm'; Filter = 'kotlinx-serialization-json-jvm-1.7.3.jar' },
    @{ Path = Join-Path $cache 'junit\junit'; Filter = 'junit-4.13.2.jar' },
    @{ Path = Join-Path $cache 'org.jetbrains.intellij.deps\trove4j'; Filter = 'trove4j-*.jar' },
    @{ Path = Join-Path $cache 'org.jetbrains.kotlin\kotlin-daemon-embeddable'; Filter = 'kotlin-daemon-embeddable-*.jar' },
    @{ Path = Join-Path $cache 'org.jetbrains.kotlin\kotlin-script-runtime'; Filter = 'kotlin-script-runtime-*.jar' },
    @{ Path = Join-Path $cache 'org.jetbrains\annotations'; Filter = 'annotations-23.0.0.jar' },
    @{ Path = Join-Path $cache 'org.hamcrest\hamcrest-core'; Filter = 'hamcrest-core-1.3.jar' }
)

$jars = @{}
foreach ($pattern in $jarPatterns) {
    $jar = Find-Jar -Path $pattern.Path -Filter $pattern.Filter
    if ($null -eq $jar) { throw "Missing jar: $($pattern.Filter) under $($pattern.Path)" }
    $jars[$pattern.Filter] = $jar
}

$compiler = $jars['kotlin-compiler-embeddable-*.jar']
$serialization = $jars['*-embeddable-*.jar']
$compilerClasspath = @(
    $compiler,
    $jars['kotlin-stdlib-2.0.21.jar'],
    $jars['kotlinx-coroutines-core-jvm-1.9.0.jar'],
    $jars['kotlinx-serialization-core-jvm-1.7.3.jar'],
    $jars['trove4j-*.jar'],
    $jars['kotlin-daemon-embeddable-*.jar'],
    $jars['kotlin-script-runtime-*.jar'],
    $jars['annotations-23.0.0.jar']
) -join [IO.Path]::PathSeparator
$compileClasspath = @(
    $SdkPlatform,
    $jars['kotlin-stdlib-2.0.21.jar'],
    $jars['kotlinx-coroutines-core-jvm-1.9.0.jar'],
    $jars['kotlinx-serialization-core-jvm-1.7.3.jar'],
    $jars['kotlinx-serialization-json-jvm-1.7.3.jar']
) -join [IO.Path]::PathSeparator

$mainSources = @(
    (Get-ChildItem -LiteralPath (Join-Path $root 'app\src\main\java\com\expansor\keyboard\core\lang') -Filter '*.kt' -File).FullName
)
$mainSources += @(
    (Join-Path $root 'app\src\main\java\com\expansor\keyboard\core\model\Settings.kt'),
    (Join-Path $root 'app\src\main\java\com\expansor\keyboard\core\store\AtomicFiles.kt'),
    (Join-Path $root 'app\src\main\java\com\expansor\keyboard\core\store\PersonalDictionaryRepository.kt')
)
$testSources = (Get-ChildItem -LiteralPath (Join-Path $root 'app\src\test\java\com\expansor\keyboard\lang') -Filter '*.kt' -File).FullName

$mainOut = Join-Path $BuildDir 'main'
$testOut = Join-Path $BuildDir 'test'
Remove-Item -LiteralPath $mainOut, $testOut -Recurse -Force -ErrorAction SilentlyContinue
[void](New-Item -ItemType Directory -Force -Path $mainOut, $testOut)

$java = Join-Path $JavaHome 'bin\java.exe'
if (-not (Test-Path -LiteralPath $java)) { throw "java.exe not found in $JavaHome" }

Write-Host "Compiling engine sources..."
& $java -Xmx2g -cp $compilerClasspath org.jetbrains.kotlin.cli.jvm.K2JVMCompiler `
    -no-stdlib -jvm-target 17 -nowarn `
    ("-Xplugin=" + $serialization) `
    -classpath $compileClasspath -d $mainOut @mainSources
if ($LASTEXITCODE -ne 0) { throw "Compilation of the engine failed (exit $LASTEXITCODE)" }

Write-Host "Compiling tests..."
$testClasspath = @(
    $mainOut, $SdkPlatform,
    $jars['kotlin-stdlib-2.0.21.jar'],
    $jars['kotlinx-coroutines-core-jvm-1.9.0.jar'],
    $jars['kotlinx-coroutines-test-jvm-1.9.0.jar'],
    $jars['kotlinx-serialization-core-jvm-1.7.3.jar'],
    $jars['kotlinx-serialization-json-jvm-1.7.3.jar'],
    $jars['junit-4.13.2.jar'],
    $jars['hamcrest-core-1.3.jar']
) -join [IO.Path]::PathSeparator

& $java -Xmx2g -cp $compilerClasspath org.jetbrains.kotlin.cli.jvm.K2JVMCompiler `
    -no-stdlib -jvm-target 17 -nowarn `
    ("-Xfriend-paths=" + $mainOut) `
    -classpath $testClasspath -d $testOut @testSources
if ($LASTEXITCODE -ne 0) { throw "Compilation of the tests failed (exit $LASTEXITCODE)" }

Write-Host "Running tests..."
$testClasses = @(
    'com.expansor.keyboard.lang.DictionaryLexiconTest',
    'com.expansor.keyboard.lang.LexiconLoaderTest',
    'com.expansor.keyboard.lang.LexiconProviderTest',
    'com.expansor.keyboard.lang.LanguageDetectorTest',
    'com.expansor.keyboard.lang.RealAssetSmokeTest',
    'com.expansor.keyboard.lang.LexiconBenchmarkTest'
)
if ($Only -and $Only.Length -gt 0) {
    $testClasses = @($Only | ForEach-Object { if ($_ -like '*.*') { $_ } else { "com.expansor.keyboard.lang.$_" } })
}
Push-Location (Join-Path $root 'app')
try {
    & $java -Xmx2g -cp "$testOut$([IO.Path]::PathSeparator)$testClasspath" org.junit.runner.JUnitCore @testClasses
    $exit = $LASTEXITCODE
}
finally {
    Pop-Location
}
if ($exit -ne 0) { throw "Tests failed (exit $exit)" }
Write-Host "OK"
