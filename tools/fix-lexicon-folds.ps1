# Drops accent-less misspellings from the lexicon assets, using the AOSP dictionary as the judge.
#
# The frequency lists come from real subtitles, so they carry the misspelling next to the real
# word: "nao" as well as "não", "voce" as well as "você". That breaks autocorrection in the worst
# possible way, because the policy never touches a word the dictionary already knows — "nao"
# would be accepted forever, and "nao -> não" would never happen.
#
# A plain accent-insensitive deduplication is not acceptable: in Portuguese the accented and
# unaccented spellings are frequently *different words* ("e"/"é", "esta"/"está", "por"/"pôr",
# "avo"/"avô"), and removing the accented one is a disaster.
#
# Rule: drop an unaccented word W when
#   (a) an accented spelling A of the same fold exists in the list and is at least
#       [Threshold] times more frequent than W,
#   (b) W is **not** a word of the AOSP LatinIME dictionary for that language.
# "nao" fails (b) and is rare next to "não", so it goes; "e" passes (b) and stays, and so does
# "é"; "maria" is more frequent than "maría" and survives the ratio test.
#
# Run after tools/build-lexicon.ps1:
#   powershell -ExecutionPolicy Bypass -File tools/fix-lexicon-folds.ps1 [-Threshold 10] [-WhatIf]
param(
    [double]$Threshold = 10.0,
    [switch]$WhatIf
)

$ErrorActionPreference = 'Stop'
$root = Split-Path -Parent $PSScriptRoot
$lexiconDir = Join-Path $root 'app\src\main\assets\lexicon'
$sourceDir = Join-Path $root 'tools\data-src'

$specs = @(
    @{ Words = 'pt_br.txt'; Aosp = 'aosp-latinime-pt_BR.txt' },
    @{ Words = 'en.txt';    Aosp = 'aosp-latinime-en.txt' }
)

function Get-FoldKey([string]$word) {
    $normalized = $word.Normalize([System.Text.NormalizationForm]::FormD)
    $builder = New-Object System.Text.StringBuilder
    foreach ($ch in $normalized.ToCharArray()) {
        if ([System.Globalization.CharUnicodeInfo]::GetUnicodeCategory($ch) -ne
            [System.Globalization.UnicodeCategory]::NonSpacingMark) {
            [void]$builder.Append($ch)
        }
    }
    return $builder.ToString().ToLowerInvariant()
}

function Get-AccentCount([string]$word) {
    $count = 0
    foreach ($ch in $word.ToCharArray()) { if ([int]$ch -gt 127) { $count++ } }
    return $count
}

function Read-AospWords([string]$path) {
    $set = New-Object 'System.Collections.Generic.HashSet[string]' ([System.StringComparer]::Ordinal)
    if (-not (Test-Path -LiteralPath $path)) {
        Write-Host ("  WARNING: AOSP dictionary not found: " + $path)
        return $set
    }
    $reader = New-Object System.IO.StreamReader($path, [System.Text.Encoding]::UTF8)
    try {
        while ($null -ne ($line = $reader.ReadLine())) {
            $index = $line.IndexOf('word=')
            if ($index -lt 0) { continue }
            $start = $index + 5
            $end = $line.IndexOf(',', $start)
            if ($end -lt 0) { $end = $line.Length }
            if ($end -gt $start) { [void]$set.Add($line.Substring($start, $end - $start)) }
        }
    } finally {
        $reader.Dispose()
    }
    return $set
}

foreach ($spec in $specs) {
    $path = Join-Path $lexiconDir $spec.Words
    if (-not (Test-Path -LiteralPath $path)) { Write-Host ("missing: " + $path); continue }

    $lines = [System.IO.File]::ReadAllLines($path, [System.Text.Encoding]::UTF8)

    $accentedFolds = @{}
    foreach ($line in $lines) {
        if ([string]::IsNullOrWhiteSpace($line)) { continue }
        $parts = $line.Split([char]9)
        if ($parts.Length -lt 2) { continue }
        if ((Get-AccentCount $parts[0]) -gt 0) {
            $freq = 0
            [void][int]::TryParse($parts[1], [ref]$freq)
            $key = Get-FoldKey $parts[0]
            if (-not $accentedFolds.ContainsKey($key) -or $accentedFolds[$key] -lt $freq) {
                $accentedFolds[$key] = $freq
            }
        }
    }

    $aosp = Read-AospWords (Join-Path $sourceDir $spec.Aosp)

    $kept = New-Object System.Collections.Generic.List[string]
    $dropped = New-Object System.Collections.Generic.List[string]
    foreach ($line in $lines) {
        if ([string]::IsNullOrWhiteSpace($line)) { continue }
        $parts = $line.Split([char]9)
        if ($parts.Length -lt 2) { continue }
        $word = $parts[0]
        $drop = $false
        if ((Get-AccentCount $word) -eq 0) {
            $key = Get-FoldKey $word
            if ($accentedFolds.ContainsKey($key)) {
                $freq = 0
                [void][int]::TryParse($parts[1], [ref]$freq)
                $dominant = $accentedFolds[$key] -ge [Math]::Max(1, $Threshold * [Math]::Max(1, $freq))
                if ($dominant -and -not $aosp.Contains($word)) { $drop = $true }
            }
        }
        if ($drop) { $dropped.Add($word) } else { $kept.Add($line) }
    }

    Write-Host ("{0}: kept {1}, dropped {2} accent-less misspellings" -f $spec.Words, $kept.Count, $dropped.Count)
    if ($dropped.Count -gt 0) {
        Write-Host ("  examples: " + (($dropped | Select-Object -First 15) -join ', '))
    }
    if (-not $WhatIf) {
        [System.IO.File]::WriteAllLines($path, $kept, (New-Object System.Text.UTF8Encoding($false)))
    }
}
