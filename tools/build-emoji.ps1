# Gera e valida o asset de emojis do Expansor.
#
#   powershell -ExecutionPolicy Bypass -File tools/build-emoji.ps1
#   powershell -ExecutionPolicy Bypass -File tools/build-emoji.ps1 -ValidateOnly
#   powershell -ExecutionPolicy Bypass -File tools/build-emoji.ps1 -UnicodeData tools/emoji-test.txt
#
# Entrada : tools/emoji-source.txt   (formato: emoji|nome|palavra,palavra,...|tom)
# Saida   : app/src/main/assets/emoji/emojis.json  (UTF-8 sem BOM)
#
# A coluna "tom" vale 1 quando o emoji aceita modificador de tom de pele
# (U+1F3FB..U+1F3FF). Os valores do arquivo foram conferidos contra
# https://unicode.org/Public/emoji/latest/emoji-test.txt (versao 18.0).
param(
    [string]$Source = "",
    [string]$Out = "",
    [string]$UnicodeData = "",
    [switch]$ValidateOnly
)

$ErrorActionPreference = 'Stop'
$utf8Console = New-Object System.Text.UTF8Encoding($false)
try { [Console]::OutputEncoding = $utf8Console } catch { }
$root = Split-Path -Parent (Split-Path -Parent $MyInvocation.MyCommand.Path)
if (-not $Source) { $Source = Join-Path $root 'tools\emoji-source.txt' }
if (-not $Out) { $Out = Join-Path $root 'app\src\main\assets\emoji\emojis.json' }

# Ordem oficial das categorias + rotulo em pt-BR usado no JSON.
$categoryLabels = [ordered]@{
    'carinhas'  = 'Carinhas'
    'pessoas'   = 'Pessoas'
    'animais'   = 'Animais e natureza'
    'comidas'   = 'Comidas e bebidas'
    'atividades'= 'Atividades'
    'viagem'    = 'Viagem e lugares'
    'objetos'   = 'Objetos'
    'simbolos'  = 'Simbolos'
    'bandeiras' = 'Bandeiras'
}

$errors = New-Object System.Collections.Generic.List[string]
$warnings = New-Object System.Collections.Generic.List[string]

function Get-CodePoints([string]$text) {
    $list = New-Object System.Collections.Generic.List[int]
    $i = 0
    while ($i -lt $text.Length) {
        $cp = [char]::ConvertToUtf32($text, $i)
        $list.Add($cp)
        if ([char]::IsHighSurrogate($text[$i]) -and ($i + 1) -lt $text.Length) { $i += 2 } else { $i += 1 }
    }
    return $list
}

function Get-LastCodePoint([string]$text) {
    $cps = Get-CodePoints $text
    return $cps[$cps.Count - 1]
}

function Test-Grapheme([string]$emoji, [string]$name) {
    $elements = New-Object System.Collections.Generic.List[object]
    $e = [System.Globalization.StringInfo]::GetTextElementEnumerator($emoji)
    while ($e.MoveNext()) { [void]$elements.Add($e.GetTextElement()) }
    if ($elements.Count -le 1) { return $true }
    $arr = $elements.ToArray()
    for ($i = 1; $i -lt $arr.Count; $i++) {
        $first = (Get-CodePoints $arr[$i])[0]
        $isModifier = ($first -ge 0x1F3FB -and $first -le 0x1F3FF)
        $isKeycap = ($first -eq 0x20E3)
        $isTag = ($first -ge 0xE0020 -and $first -le 0xE007F)
        $isRegional = ($first -ge 0x1F1E6 -and $first -le 0x1F1FF)
        $isZwj = ($first -eq 0x200D)
        $joinedByZwj = ((Get-LastCodePoint $arr[$i - 1]) -eq 0x200D)
        if (-not ($isModifier -or $isKeycap -or $isTag -or $isRegional -or $isZwj -or $joinedByZwj)) {
            $errors.Add("$name : '$emoji' nao e um unico grapheme (elemento $i comeca em U+$($first.ToString('X')))")
            return $false
        }
    }
    return $true
}

# --- leitura e validacao da fonte ---------------------------------------------------------
$lines = [System.IO.File]::ReadAllLines($Source, [System.Text.Encoding]::UTF8)
$entries = New-Object System.Collections.Generic.List[object]
$seen = New-Object 'System.Collections.Generic.Dictionary[string,string]' ([System.StringComparer]::Ordinal)
$currentCat = $null
$order = New-Object System.Collections.Generic.List[string]
$counts = @{}

foreach ($raw in $lines) {
    $line = $raw.Trim().TrimStart([char]0xFEFF)
    if ($line.Length -eq 0) { continue }
    if ($line.StartsWith('#')) {
        $currentCat = $line.Substring(1).Trim()
        if (-not $categoryLabels.Contains($currentCat)) {
            $errors.Add("categoria desconhecida: '$currentCat'")
        } elseif ($order.Contains($currentCat)) {
            $errors.Add("categoria repetida: '$currentCat'")
        } else {
            $order.Add($currentCat)
            $counts[$currentCat] = 0
        }
        continue
    }
    if (-not $currentCat) { $errors.Add("entrada fora de categoria: $line"); continue }

    $f = $line.Split('|')
    if ($f.Length -ne 4) { $errors.Add("esperava 4 campos, achei $($f.Length): $line"); continue }
    $emoji = $f[0].Trim()
    $name = $f[1].Trim()
    $flag = $f[3].Trim()

    if ($emoji.Length -eq 0) { $errors.Add("emoji vazio: $line"); continue }
    if ($name.Length -eq 0) { $errors.Add("nome vazio: $line"); continue }
    if ($flag -ne '0' -and $flag -ne '1') { $errors.Add("coluna de tom invalida ('$flag'): $line"); continue }

    $seenKeywords = New-Object 'System.Collections.Generic.Dictionary[string,bool]' ([System.StringComparer]::Ordinal)
    $keywords = New-Object System.Collections.Generic.List[string]
    foreach ($k in $f[2].Split(',')) {
        $kw = $k.Trim().ToLowerInvariant()
        if ($kw.Length -eq 0) { continue }
        if ($seenKeywords.ContainsKey($kw)) {
            $warnings.Add("$name : palavra-chave repetida '$kw'")
            continue
        }
        $seenKeywords[$kw] = $true
        $keywords.Add($kw)
    }
    if ($keywords.Count -lt 2) { $errors.Add("$name : menos de 2 palavras-chave") }

    if ($seen.ContainsKey($emoji)) {
        $errors.Add("emoji duplicado: $emoji (em '$($seen[$emoji])' e '$currentCat')")
        continue
    }
    $seen[$emoji] = $currentCat

    [void](Test-Grapheme $emoji $name)

    $entries.Add([pscustomobject]@{
        Category = $currentCat
        Emoji    = $emoji
        Name     = $name
        Keywords = $keywords
        SkinTone = ($flag -eq '1')
    })
    $counts[$currentCat] = $counts[$currentCat] + 1
}

foreach ($c in $categoryLabels.Keys) {
    if (-not $order.Contains($c)) { $errors.Add("categoria ausente na fonte: '$c'") }
}
if ($entries.Count -eq 0) { $errors.Add('nenhum emoji na fonte') }

# --- conferencia opcional contra o emoji-test.txt da Unicode -------------------------------
if ($UnicodeData) {
    if (-not (Test-Path $UnicodeData)) {
        $errors.Add("emoji-test.txt nao encontrado: $UnicodeData")
    } else {
        $qualified = New-Object 'System.Collections.Generic.Dictionary[string,bool]' ([System.StringComparer]::Ordinal)
        $q = [System.IO.File]::ReadAllLines($UnicodeData, [System.Text.Encoding]::UTF8)
        foreach ($u in $q) {
            if ($u -notmatch '^([0-9A-F ]+?)\s*;\s*(fully-qualified|component)\s*#') { continue }
            $key = ($matches[1].Trim() -split '\s+') -join ' '
            $qualified[$key] = $true
        }
        foreach ($entry in $entries) {
            $key = ((Get-CodePoints $entry.Emoji) | ForEach-Object { $_.ToString('X').PadLeft(4, '0') }) -join ' '
            if (-not $qualified.ContainsKey($key)) {
                $errors.Add("$($entry.Name) : '$($entry.Emoji)' [$key] nao consta como fully-qualified no emoji-test.txt")
            }
        }
    }
}

# --- escrita do JSON ----------------------------------------------------------------------
function ConvertTo-JsonString([string]$value) {
    $sb = New-Object System.Text.StringBuilder
    foreach ($ch in $value.ToCharArray()) {
        switch ($ch) {
            '"'  { [void]$sb.Append('\"'); continue }
            '\'  { [void]$sb.Append('\\'); continue }
            "`n" { [void]$sb.Append('\n'); continue }
            "`r" { [void]$sb.Append('\r'); continue }
            "`t" { [void]$sb.Append('\t'); continue }
            default {
                if ([int]$ch -lt 0x20) { [void]$sb.Append(('\u{0:x4}' -f [int]$ch)) }
                else { [void]$sb.Append($ch) }
            }
        }
    }
    return $sb.ToString()
}

if (-not $ValidateOnly -and $errors.Count -eq 0) {
    $json = New-Object System.Text.StringBuilder
    [void]$json.Append("{`n  `"version`": 1,`n  `"categories`": [`n")
    for ($c = 0; $c -lt $order.Count; $c++) {
        $cat = $order[$c]
        [void]$json.Append("    {`"id`": `"$(ConvertTo-JsonString $cat)`", `"label`": `"$(ConvertTo-JsonString $categoryLabels[$cat])`", `"emojis`": [`n")
        $catEntries = @($entries | Where-Object { $_.Category -eq $cat })
        for ($i = 0; $i -lt $catEntries.Count; $i++) {
            $e = $catEntries[$i]
            $kws = ($e.Keywords | ForEach-Object { '"' + (ConvertTo-JsonString $_) + '"' }) -join ', '
            $tone = if ($e.SkinTone) { 'true' } else { 'false' }
            [void]$json.Append("      {`"emoji`": `"$(ConvertTo-JsonString $e.Emoji)`", `"name`": `"$(ConvertTo-JsonString $e.Name)`", `"keywords`": [$kws], `"skinTones`": $tone}")
            [void]$json.Append($(if ($i -lt $catEntries.Count - 1) { ",`n" } else { "`n" }))
        }
        [void]$json.Append("    ]}")
        [void]$json.Append($(if ($c -lt $order.Count - 1) { ",`n" } else { "`n" }))
    }
    [void]$json.Append("  ]`n}`n")

    $dir = Split-Path -Parent $Out
    if (-not (Test-Path $dir)) { New-Item -ItemType Directory -Force -Path $dir | Out-Null }
    $utf8NoBom = New-Object System.Text.UTF8Encoding($false)
    [System.IO.File]::WriteAllText($Out, $json.ToString(), $utf8NoBom)
}

# --- revalidacao do JSON gravado -----------------------------------------------------------
$jsonOk = $null
if ((Test-Path $Out) -and -not $ValidateOnly) {
    try {
        $parsed = Get-Content -Path $Out -Raw -Encoding UTF8 | ConvertFrom-Json
        $jsonOk = $parsed
    } catch {
        $errors.Add("o JSON gravado nao abre: $($_.Exception.Message)")
    }
}

# --- relatorio ----------------------------------------------------------------------------
$total = $entries.Count
Write-Host ''
Write-Host "Emojis: $total  |  categorias: $($order.Count)  |  com tom de pele: $(@($entries | Where-Object { $_.SkinTone }).Count)"
foreach ($c in $order) {
    $w = '{0,5}' -f $counts[$c]
    Write-Host ("  {0,-12} {1}" -f $c, "$w emojis  ($($categoryLabels[$c]))")
}
if (Test-Path $Out) {
    $size = (Get-Item $Out).Length
    Write-Host ("Asset: {0}  ({1:N1} KB)" -f $Out, ($size / 1KB))
    if ($jsonOk) {
        $recount = 0
        foreach ($c in $jsonOk.categories) { $recount += @($c.emojis).Count }
        Write-Host ("JSON reconferido: {0} emojis em {1} categorias" -f $recount, $jsonOk.categories.Count)
        if ($recount -ne $total) { $errors.Add("o JSON gravado tem $recount emojis, a fonte tem $total") }
    }
    if ($size -gt 600KB) { $warnings.Add('asset acima de 600 KB') }
}
if ($warnings.Count -gt 0) {
    Write-Host ''
    foreach ($w in $warnings) { Write-Host "aviso: $w" }
}
if ($errors.Count -gt 0) {
    Write-Host ''
    foreach ($e in $errors) { Write-Host "ERRO: $e" }
    Write-Host ''
    throw "$($errors.Count) erro(s) de validacao"
}
Write-Host ''
Write-Host 'OK: asset valido.'
