#Requires -Version 5.1
<#
.SYNOPSIS
    Builds the Expansor keyboard lexicon assets (pt-BR + English) from open word lists.

.DESCRIPTION
    Deterministic, dependency-free (PowerShell 5.1 / .NET Framework only) pipeline that turns
    the raw frequency lists stored in tools/data-src into the tab-separated assets shipped in
    app/src/main/assets/lexicon/:

        pt_br.txt        word<TAB>frequency          (one word per line, frequency DESC)
        en.txt           word<TAB>frequency
        pt_br_bigrams.txt  "word1 word2"<TAB>frequency  (top followers per previous word)
        en_bigrams.txt

    Sources (see docs/research/D-LEX-notes.md for the exact licenses):

      * English / Portuguese unigrams - hermitdave/FrequencyWords, OpenSubtitles 2018 corpus
        https://raw.githubusercontent.com/hermitdave/FrequencyWords/master/content/2018/pt_br/pt_br_50k.txt
        https://raw.githubusercontent.com/hermitdave/FrequencyWords/master/content/2018/en/en_50k.txt
      * AOSP LatinIME dictionaries (enrichment: contractions, inflections, proper nouns)
        https://android.googlesource.com/platform/packages/inputmethods/LatinIME/+/refs/heads/main/dictionaries/
      * Tatoeba sentence exports (bigrams)
        https://downloads.tatoeba.org/exports/per_language/por/por_sentences.tsv.bz2
        https://downloads.tatoeba.org/exports/per_language/eng/eng_sentences.tsv.bz2

    The script never downloads anything: it fails with a clear message when a source file is
    missing, and simply skips a source that is optional (AOSP / Tatoeba).

    The sources are not versioned (tools/data-src is git-ignored: the Tatoeba English export
    alone exceeds GitHub's 100 MB file limit). To rebuild the assets, download them into
    tools/data-src with these exact names:

        frequencywords-2018-pt_br-50k.txt   pt_br_50k.txt    (URL above)
        frequencywords-2018-en-50k.txt      en_50k.txt       (URL above)
        aosp-latinime-pt_BR.txt             gunzip pt_BR_wordlist.combined.gz
        aosp-latinime-en.txt                gunzip en_wordlist.combined.gz
        tatoeba-por-sentences.tsv           bunzip2 por_sentences.tsv.bz2
        tatoeba-eng-sentences.tsv           bunzip2 eng_sentences.tsv.bz2

.EXAMPLE
    powershell -NoProfile -ExecutionPolicy Bypass -File tools\build-lexicon.ps1

.EXAMPLE
    # only the unigram assets, no bigrams (useful while iterating on the cleaner)
    .\tools\build-lexicon.ps1 -SkipBigrams -SkipEnrichment
#>
[CmdletBinding()]
param(
    # Where the downloaded raw lists live. Defaults to <script dir>\data-src.
    [string]$SourceDir,

    # Where the generated assets are written. Defaults to the app assets folder.
    [string]$OutDir,

    # Maximum number of corpus words kept per language.
    [int]$MaxWords = 40000,

    # Corpus entries below this frequency are dropped before the cap is applied.
    [int]$MinFrequency = 100,

    # Words longer than this are dropped (matches the runtime's MAX_WORD_LENGTH).
    [int]$MaxWordLength = 32,

    # Maximum number of AOSP-only words appended after the corpus words.
    [int]$MaxAospExtras = 6000,

    # Only words in the first N (most frequent) entries may start a bigram.
    [int]$BigramPrevWords = 6000,

    # Top followers kept per previous word.
    [int]$MaxBigramFollowers = 6,

    # A bigram seen fewer times than this is noise.
    [int]$MinBigramCount = 3,

    # Hard cap on the size of each bigram asset.
    [int]$MaxBigramLines = 50000,

    # Skip the bigram assets entirely (predictNext then returns an empty list).
    [switch]$SkipBigrams,

    # Skip the AOSP enrichment step.
    [switch]$SkipEnrichment
)

$ErrorActionPreference = 'Stop'
Set-StrictMode -Version Latest

# $PSScriptRoot is not available while the param block is evaluated on PowerShell 5.1, so the
# two directory defaults are resolved here.
if (-not $SourceDir -or $SourceDir.Length -eq 0) {
    $SourceDir = Join-Path $PSScriptRoot 'data-src'
}
if (-not $OutDir -or $OutDir.Length -eq 0) {
    $OutDir = Join-Path (Split-Path -Parent $PSScriptRoot) 'app\src\main\assets\lexicon'
}

# ---------------------------------------------------------------------------------------------
# Word model
# ---------------------------------------------------------------------------------------------

# A clean word is lowercase letters (any script, diacritics included) optionally joined by a
# single inner apostrophe or hyphen: "você", "casa", "d'água", "guarda-roupa". Everything else
# (digits, dots, slashes, URLs, symbols) is rejected by construction.
$script:WordRx = [System.Text.RegularExpressions.Regex]::new(
    "^[\p{L}\p{M}]+(?:['\-][\p{L}\p{M}]+)*$",
    [System.Text.RegularExpressions.RegexOptions]::Compiled)

# Per-language tables. SingleLetterExtra extends the generic "aeoy" rule with letters that are
# real words in that language ("à", "é", "i"); without them autocorrect would not know that a
# standalone "à" or "I" is a word.
$script:Languages = @(
    @{
        Code              = 'pt_br'
        Label             = 'pt-BR'
        CorpusFile        = 'frequencywords-2018-pt_br-50k.txt'
        AospFile          = 'aosp-latinime-pt_BR.txt'
        SentenceFile      = 'tatoeba-por-sentences.tsv'
        SingleLetterExtra = @('à', 'á', 'â', 'ã', 'é', 'ê', 'í', 'ó', 'ô', 'õ', 'ú')
    },
    @{
        Code              = 'en'
        Label             = 'en'
        CorpusFile        = 'frequencywords-2018-en-50k.txt'
        AospFile          = 'aosp-latinime-en.txt'
        SentenceFile      = 'tatoeba-eng-sentences.tsv'
        SingleLetterExtra = @('i')
    }
)

# Single letters we keep: the generic set plus the language extras.
function Get-AllowedSingleLetters {
    param([hashtable]$Spec)
    $set = New-Object 'System.Collections.Generic.HashSet[string]'
    foreach ($c in @('a', 'e', 'o', 'y')) { [void]$set.Add($c) }
    foreach ($c in $Spec.SingleLetterExtra) { [void]$set.Add($c) }
    return $set
}

<#
    Normalizes and validates one raw token. Returns the cleaned (lowercase) word, or $null when
    the token must be dropped: empty, too long, contains digits/punctuation, starts or ends with
    an apostrophe/hyphen, or is a single letter we do not want.
#>
function ConvertTo-LexiconWord {
    param(
        [string]$Token,
        [System.Collections.Generic.HashSet[string]]$SingleLetters
    )
    if ($null -eq $Token) { return $null }
    $w = $Token.Trim()
    if ($w.Length -eq 0) { return $null }
    if ($w.Length -gt $MaxWordLength) { return $null }
    $w = $w.ToLowerInvariant()
    if ($w.Length -gt $MaxWordLength) { return $null }   # lowercasing may expand (İ -> i̇)
    if (-not $script:WordRx.IsMatch($w)) { return $null }
    if ($w.Length -eq 1 -and -not $SingleLetters.Contains($w)) { return $null }
    return $w
}

# ---------------------------------------------------------------------------------------------
# Source readers
# ---------------------------------------------------------------------------------------------

<#
    Reads one FrequencyWords "<word> <count>" list (already sorted by count DESC) and returns the
    cleaned, deduplicated, frequency-capped word list, preserving the descending order.
#>
function Read-CorpusWords {
    param(
        [string]$Path,
        [System.Collections.Generic.HashSet[string]]$SingleLetters
    )

    $words = New-Object 'System.Collections.Generic.List[string]'
    $freqs = New-Object 'System.Collections.Generic.List[int]'
    $seen = New-Object 'System.Collections.Generic.HashSet[string]'
    $lineNo = 0
    $previousFrequency = [int]::MaxValue

    foreach ($line in [System.IO.File]::ReadLines($Path)) {
        $lineNo++
        $s = $line.Trim()
        if ($s.Length -eq 0) { continue }
        $sp = $s.LastIndexOf(' ')
        if ($sp -le 0 -or $sp -ge ($s.Length - 1)) { continue }
        $count = 0
        if (-not [int]::TryParse($s.Substring($sp + 1), [ref]$count)) { continue }

        # The pipeline depends on the source being sorted: assert it instead of silently
        # producing a wrongly ordered asset.
        if ($count -gt $previousFrequency) {
            throw "$Path line $lineNo is out of order ($count > $previousFrequency). The source must be sorted by frequency DESC."
        }
        $previousFrequency = $count

        if ($count -lt $MinFrequency) { break }   # sorted: everything below is smaller
        $w = ConvertTo-LexiconWord -Token $s.Substring(0, $sp) -SingleLetters $SingleLetters
        if ($null -eq $w) { continue }
        if ($words.Count -ge $MaxWords) { break }
        if ($seen.Add($w)) {
            $words.Add($w)
            $freqs.Add($count)
        }
    }

    return @{ Words = $words; Freqs = $freqs; Seen = $seen }
}

<#
    Reads the AOSP LatinIME dictionary (" word=<word>,f=<log freq>,flags=...") and returns the
    words that the corpus list did not contain, ordered by AOSP weight (highest first).
    AOSP frequencies live on a different scale (1..221, log-like), so they are only used to
    rank the extras among themselves.
#>
function Read-AospExtras {
    param(
        [string]$Path,
        [System.Collections.Generic.HashSet[string]]$Seen,
        [System.Collections.Generic.HashSet[string]]$SingleLetters
    )

    $rx = [System.Text.RegularExpressions.Regex]::new('^ word=([^,]*),f=(\d+)')
    $extraFreq = New-Object 'System.Collections.Generic.List[int]'
    $extraWord = New-Object 'System.Collections.Generic.List[string]'
    $added = New-Object 'System.Collections.Generic.HashSet[string]'
    $maxAospF = 1

    foreach ($line in [System.IO.File]::ReadLines($Path)) {
        $m = $rx.Match($line)
        if (-not $m.Success) { continue }
        $f = [int]$m.Groups[2].Value
        $w = ConvertTo-LexiconWord -Token $m.Groups[1].Value -SingleLetters $SingleLetters
        if ($null -eq $w) { continue }
        if ($Seen.Contains($w)) { continue }
        if (-not $added.Add($w)) { continue }
        if ($f -gt $maxAospF) { $maxAospF = $f }
        $extraWord.Add($w)
        $extraFreq.Add($f)
    }

    if ($extraWord.Count -eq 0) { return @{ Words = $extraWord; Freqs = $extraFreq; MaxF = $maxAospF } }

    # Sort by AOSP weight ascending, then read the array backwards (highest first).
    $freqArray = $extraFreq.ToArray()
    $wordArray = $extraWord.ToArray()
    [Array]::Sort($freqArray, $wordArray)

    $sortedWords = New-Object 'System.Collections.Generic.List[string]'
    $sortedFreqs = New-Object 'System.Collections.Generic.List[int]'
    $take = [Math]::Min($MaxAospExtras, $wordArray.Length)
    for ($i = 0; $i -lt $take; $i++) {
        $idx = $wordArray.Length - 1 - $i
        $sortedWords.Add($wordArray[$idx])
        $sortedFreqs.Add($freqArray[$idx])
    }

    return @{ Words = $sortedWords; Freqs = $sortedFreqs; MaxF = $maxAospF }
}

# ---------------------------------------------------------------------------------------------
# Bigrams
# ---------------------------------------------------------------------------------------------

<#
    Counts bigrams over a Tatoeba sentences export (id<TAB>lang<TAB>sentence) and keeps the top
    followers of the most frequent words.

    Only pairs whose two words are both in the generated lexicon are counted, and only words in
    the first $BigramPrevWords lexicon entries may start a pair, which bounds memory without
    losing anything the keyboard can actually use (predictNext can only propose words that are
    in the lexicon anyway).
#>
function Build-Bigrams {
    param(
        [string]$SentenceFile,
        [System.Collections.Generic.List[string]]$Words,
        [System.Collections.Generic.List[int]]$Freqs
    )

    $index = New-Object 'System.Collections.Generic.Dictionary[string,int]' ([StringComparer]::Ordinal)
    for ($i = 0; $i -lt $Words.Count; $i++) { $index[$Words[$i]] = $i }

    $prevTop = New-Object 'System.Collections.Generic.HashSet[int]'
    $prevLimit = [Math]::Min($BigramPrevWords, $Words.Count)
    for ($i = 0; $i -lt $prevLimit; $i++) { [void]$prevTop.Add($i) }

    # Characters trimmed from both ends of a raw whitespace token. Inner punctuation is never
    # trimmed: a token that still contains a digit or a slash simply is not in the lexicon and
    # is discarded by the dictionary lookup below.
    $punctuation = [char[]]@(
        [char]',', [char]'.', [char]'!', [char]'?', [char]'"', [char]';', [char]':',
        [char]'(', [char]')', [char]'[', [char]']', [char]'{', [char]'}', [char]'-',
        [char]'_', [char]'/', [char]'\', [char]'*', [char]'+', [char]'=', [char]'~',
        [char]'|', [char]'<', [char]'>', [char]'#', [char]'$', [char]'%', [char]'&',
        [char]0x00AB, [char]0x00BB, [char]0x00A1, [char]0x00BF, [char]0x2018, [char]0x2019,
        [char]0x201C, [char]0x201D, [char]0x2013, [char]0x2014, [char]0x2026
    )
    $tabSep = [char[]]@([char]9)
    $spaceSep = [char[]]@([char]32)

    # key = previousIndex * 65536 + nextIndex (both < 65536), so a plain int key is enough.
    $counts = New-Object 'System.Collections.Generic.Dictionary[int,int]'
    $reader = [System.IO.File]::OpenText($SentenceFile)
    $lines = 0
    try {
        while ($null -ne ($line = $reader.ReadLine())) {
            $lines++
            $parts = $line.Split($tabSep, 2)
            if ($parts.Length -lt 2) { continue }
            $text = $parts[1]
            if ($text.Length -eq 0) { continue }
            $previous = -1
            foreach ($token in $text.Split($spaceSep)) {
                if ($token.Length -eq 0) { continue }
                $w = $token.Trim($punctuation)
                if ($w.Length -eq 0) { continue }
                if ($w.Length -gt $MaxWordLength) { $previous = -1; continue }
                $w = $w.ToLowerInvariant()
                $ci = 0
                if (-not $index.TryGetValue($w, [ref]$ci)) { $previous = -1; continue }
                if ($previous -ge 0 -and $prevTop.Contains($previous)) {
                    $key = $previous * 65536 + $ci
                    $value = 0
                    if ($counts.TryGetValue($key, [ref]$value)) { $counts[$key] = $value + 1 }
                    else { $counts[$key] = 1 }
                }
                $previous = $ci
            }
        }
    }
    finally {
        $reader.Dispose()
    }

    # --- keep the top N followers of every previous word, then the strongest pairs overall ---
    $entryCount = $counts.Count
    $pairKeys = [long[]]::new($entryCount)      # (previous << 32) | (0xFFFFFFFF - count)
    $pairData = [int[]]::new($entryCount)       # the raw dictionary key
    $n = 0
    foreach ($kv in $counts.GetEnumerator()) {
        $count = $kv.Value
        if ($count -lt $MinBigramCount) { continue }
        $previous = [int]($kv.Key -shr 16)
        $pairKeys[$n] = ([long]$previous -shl 32) -bor ([long]([uint32]::MaxValue - [uint32]$count))
        $pairData[$n] = $kv.Key
        $n++
    }
    if ($n -lt $entryCount) {
        [Array]::Resize([ref]$pairKeys, $n)
        [Array]::Resize([ref]$pairData, $n)
    }
    [Array]::Sort($pairKeys, $pairData)

    # Walk the sorted array (previous word ascending, count descending) keeping the first
    # $MaxBigramFollowers entries of each previous word.
    $selectedData = New-Object 'System.Collections.Generic.List[int]'
    $selectedCount = New-Object 'System.Collections.Generic.List[int]'
    $currentPrev = -1
    $seenForPrev = 0
    for ($i = 0; $i -lt $pairData.Length; $i++) {
        $previous = [int]($pairKeys[$i] -shr 32)
        $count = [int]([uint32]::MaxValue - [uint32]($pairKeys[$i] -band 0xFFFFFFFFL))
        if ($previous -ne $currentPrev) {
            $currentPrev = $previous
            $seenForPrev = 0
        }
        if ($seenForPrev -ge $MaxBigramFollowers) { continue }
        $seenForPrev++
        $selectedData.Add($pairData[$i])
        $selectedCount.Add($count)
    }

    # Final ranking: strongest pairs first.
    $countArray = $selectedCount.ToArray()
    $dataArray = $selectedData.ToArray()
    [Array]::Sort($countArray, $dataArray)

    $limit = [Math]::Min($MaxBigramLines, $dataArray.Length)
    $linesOut = New-Object 'System.Collections.Generic.List[string]'
    for ($i = 0; $i -lt $limit; $i++) {
        $idx = $dataArray.Length - 1 - $i
        $key = $dataArray[$idx]
        $previous = $Words[[int]($key -shr 16)]
        $next = $Words[$key -band 0xFFFF]
        $linesOut.Add($previous + ' ' + $next + [char]9 + $countArray[$idx])
    }

    Write-Host ("  bigrams: {0} sentences, {1} distinct pairs, {2} written" -f $lines, $counts.Count, $linesOut.Count)
    return $linesOut
}

# ---------------------------------------------------------------------------------------------
# Output
# ---------------------------------------------------------------------------------------------

<#
    Writes the lines as UTF-8 without BOM, LF line endings: stable byte-for-byte output, which
    is what makes the generated assets reviewable in git.
#>
function Write-AssetFile {
    param(
        [string]$Path,
        [System.Collections.Generic.List[string]]$Lines
    )
    $builder = New-Object System.Text.StringBuilder
    foreach ($line in $Lines) {
        [void]$builder.Append($line)
        [void]$builder.Append("`n")
    }
    $utf8 = New-Object System.Text.UTF8Encoding($false)
    [System.IO.File]::WriteAllText($Path, $builder.ToString(), $utf8)
}

function Format-Size {
    param([long]$Bytes)
    if ($Bytes -ge 1048576) { return ('{0:N2} MB' -f ($Bytes / 1048576.0)) }
    if ($Bytes -ge 1024) { return ('{0:N1} KB' -f ($Bytes / 1024.0)) }
    return ('{0} B' -f $Bytes)
}

# ---------------------------------------------------------------------------------------------
# Main
# ---------------------------------------------------------------------------------------------

if (-not (Test-Path -LiteralPath $SourceDir)) {
    throw "Source directory not found: $SourceDir"
}
[void](New-Item -ItemType Directory -Force -Path $OutDir)
$OutDir = (Resolve-Path -LiteralPath $OutDir).Path

Write-Host "Expansor lexicon build"
Write-Host "  sources : $SourceDir"
Write-Host "  output  : $OutDir"
Write-Host ""

$report = New-Object 'System.Collections.Generic.List[string]'
$totalStart = [System.Diagnostics.Stopwatch]::StartNew()

foreach ($spec in $script:Languages) {
    $stopwatch = [System.Diagnostics.Stopwatch]::StartNew()
    $code = $spec.Code
    Write-Host ("[{0}]" -f $spec.Label)

    $corpusPath = Join-Path $SourceDir $spec.CorpusFile
    if (-not (Test-Path -LiteralPath $corpusPath)) {
        throw "Missing corpus source: $corpusPath (see the header of this script for the download URL)."
    }
    $singleLetters = Get-AllowedSingleLetters -Spec $spec
    $corpus = Read-CorpusWords -Path $corpusPath -SingleLetters $singleLetters
    $words = $corpus.Words
    $freqs = $corpus.Freqs
    $seen = $corpus.Seen
    Write-Host ("  corpus      : {0} words kept ({1} ms)" -f $words.Count, $stopwatch.ElapsedMilliseconds)

    if (-not $SkipEnrichment) {
        $aospPath = Join-Path $SourceDir $spec.AospFile
        if (Test-Path -LiteralPath $aospPath) {
            $stopwatch.Restart()
            $extras = Read-AospExtras -Path $aospPath -Seen $seen -SingleLetters $singleLetters
            $maxF = $extras.MaxF
            if ($maxF -lt 1) { $maxF = 1 }
            for ($i = 0; $i -lt $extras.Words.Count; $i++) {
                # Synthetic frequency: keeps the AOSP ordering, stays strictly below the corpus
                # floor so enriched words never outrank a word that people actually use.
                $synthetic = [int][Math]::Round(1 + 59.0 * $extras.Freqs[$i] / $maxF)
                if ($synthetic -lt 1) { $synthetic = 1 }
                $words.Add($extras.Words[$i])
                $freqs.Add($synthetic)
            }
            Write-Host ("  enrichment  : {0} AOSP words appended ({1} ms)" -f $extras.Words.Count, $stopwatch.ElapsedMilliseconds)
        }
        else {
            Write-Host "  enrichment  : skipped (AOSP list not found)"
        }
    }

    # Final invariant: strictly non-increasing frequency, so the runtime can rely on the order
    # (index 0 = most frequent word, personal/extra words at the tail).
    for ($i = 1; $i -lt $freqs.Count; $i++) {
        if ($freqs[$i] -gt $freqs[$i - 1]) {
            throw "Internal error: frequency order violated at word '$($words[$i])'."
        }
    }

    $lines = New-Object 'System.Collections.Generic.List[string]'
    for ($i = 0; $i -lt $words.Count; $i++) {
        $lines.Add($words[$i] + [char]9 + $freqs[$i])
    }
    $wordPath = Join-Path $OutDir ($code + '.txt')
    Write-AssetFile -Path $wordPath -Lines $lines
    $wordSize = (Get-Item -LiteralPath $wordPath).Length
    $report.Add(("{0}/{1}.txt: {2} words, {3}" -f $code, $code, $words.Count, (Format-Size $wordSize)))
    Write-Host ("  words asset : {0} words, {1}" -f $words.Count, (Format-Size $wordSize))

    if (-not $SkipBigrams) {
        $sentencePath = Join-Path $SourceDir $spec.SentenceFile
        if (Test-Path -LiteralPath $sentencePath) {
            $stopwatch.Restart()
            $bigramLines = Build-Bigrams -SentenceFile $sentencePath -Words $words -Freqs $freqs
            $bigramPath = Join-Path $OutDir ($code + '_bigrams.txt')
            Write-AssetFile -Path $bigramPath -Lines $bigramLines
            $bigramSize = (Get-Item -LiteralPath $bigramPath).Length
            $report.Add(("{0}/{1}_bigrams.txt: {2} bigrams, {3}" -f $code, $code, $bigramLines.Count, (Format-Size $bigramSize)))
            Write-Host ("  bigram asset: {0} bigrams, {1} ({2} ms)" -f $bigramLines.Count, (Format-Size $bigramSize), $stopwatch.ElapsedMilliseconds)
        }
        else {
            Write-Host "  bigrams     : skipped (sentence export not found - predictNext will be empty)"
        }
    }
    Write-Host ""
}

$totalStart.Stop()
Write-Host "Done in $([int]$totalStart.Elapsed.TotalSeconds) s."
foreach ($line in $report) { Write-Host "  $line" }
