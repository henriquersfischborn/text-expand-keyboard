#Requires -Version 5.1
<#
.SYNOPSIS
    Builds the ambiguous-word context asset (pt_br_context.txt) for the Expansor corrector.

.DESCRIPTION
    The keyboard corrects a word the dictionary already knows only in one situation: when the word
    has a twin that is spelled almost the same and both spellings are real Portuguese words
    (`e`/`é`, `esta`/`está`, `pais`/`país`). There, the dictionary cannot help; only the word that
    comes *before* can. This script measures exactly that:

        count(previous word -> each variant of the family)

    Pipeline:

      1. read app/src/main/assets/lexicon/pt_br.txt and group the words into families: every set
         of words that becomes identical once the diacritics are removed;
      2. apply the curation in tools/context-families.txt (KEEP = legitimate word, DROP = corpus
         junk), drop families that are too rare to matter, and keep the result;
      3. scan a large pt-BR corpus once, counting how often each family member appears after each
         frequent word (and at the start of a sentence);
      4. write the top predecessors of every family to app/src/main/assets/lexicon/pt_br_context.txt.

    The counting pass is the only expensive part (a 1 GB corpus takes about two minutes), so it is
    done with an inlined C# class compiled by Add-Type: PowerShell alone would take hours.

    The corpus is NOT downloaded by this script and NOT versioned (tools/data-src is git-ignored).
    Download it once with:

        curl -L -o tools/data-src/opus-opensubtitles-pt.txt.gz `
             https://object.pouta.csc.fi/OPUS-OpenSubtitles/v2018/mono/pt.txt.gz

    Source: OPUS, OpenSubtitles v2018, Portuguese monolingual text (CC BY-SA 4.0 for the subtitle
    corpus as distributed by OPUS). See docs/THIRD_PARTY_LICENSES.md.

    Asset format written here (UTF-8, LF):

        FAMILY	é|e                     the variants; every one is a word the lexicon has
        KEEP	e                       a variant the prior rule may not touch (only context may)
        ele	é	88231                   count of "ele é" in the corpus
        ele	e	12044                   count of "ele e"
        ^	é	12044                   `^` = the family word opens a sentence

.EXAMPLE
    powershell -NoProfile -ExecutionPolicy Bypass -File tools\build-context.ps1

.EXAMPLE
    # quick iteration: scan only the first 2 million lines of the corpus
    .\tools\build-context.ps1 -MaxLines 2000000
#>
[CmdletBinding()]
param(
    # Where the raw sources live. Defaults to <script dir>\data-src.
    [string]$SourceDir,

    # Monolingual pt-BR corpus (.txt.gz, one sentence per line).
    [string]$CorpusFile = "opus-opensubtitles-pt.txt.gz",

    # Curated families: which spellings are real words, which corpus entries are junk.
    [string]$FamiliesFile,

    # The word list the families are derived from.
    [string]$LexiconFile,

    # Where the generated asset is written.
    [string]$OutDir,

    # A family member must appear at least this often in the corpus to be counted at all.
    [int]$MinMemberFrequency = 250,

    # The most frequent member of a family must appear at least this often.
    [int]$MinFamilyFrequency = 2000,

    # Predecessors are only counted for the N most frequent words of the lexicon: conditioning on
    # a word nobody writes is wasted bytes.
    [int]$PredecessorVocabulary = 3000,

    # Top predecessors kept per family.
    [int]$MaxPredecessors = 80,

    # A predecessor is only kept when it was seen with the family at least this often.
    [int]$MinPredecessorCount = 5,

    # Stop after this many corpus lines (0 = the whole corpus). For quick runs.
    [int]$MaxLines = 0
)

$ErrorActionPreference = "Stop"
$scriptDir = Split-Path -Parent $MyInvocation.MyCommand.Path
$root = Split-Path -Parent $scriptDir

if (-not $SourceDir) { $SourceDir = Join-Path $scriptDir "data-src" }
if (-not $FamiliesFile) { $FamiliesFile = Join-Path $scriptDir "context-families.txt" }
if (-not $LexiconFile) { $LexiconFile = Join-Path $root "app\src\main\assets\lexicon\pt_br.txt" }
if (-not $OutDir) { $OutDir = Join-Path $root "app\src\main\assets\lexicon" }

$corpusPath = Join-Path $SourceDir $CorpusFile
foreach ($required in @($corpusPath, $FamiliesFile, $LexiconFile)) {
    if (-not (Test-Path $required)) {
        throw "Missing source file: $required. See the .DESCRIPTION of tools/build-context.ps1."
    }
}

# ---------------------------------------------------------------------------------------------
# 1. Families = words that become identical once the diacritics are removed
# ---------------------------------------------------------------------------------------------

function Get-FoldedForm([string]$word) {
    $decomposed = $word.Normalize([System.Text.NormalizationForm]::FormD)
    $builder = New-Object System.Text.StringBuilder $decomposed.Length
    foreach ($ch in $decomposed.ToCharArray()) {
        # Drop the combining diacritical marks (U+0300..U+036F); keep everything else.
        if ($ch -lt [char]0x0300 -or $ch -gt [char]0x036F) { [void]$builder.Append($ch) }
    }
    return $builder.ToString()
}

Write-Host "[context] reading $LexiconFile"
$frequencies = New-Object 'System.Collections.Generic.Dictionary[string,int]'
$order = New-Object 'System.Collections.Generic.List[string]'
foreach ($line in [System.IO.File]::ReadLines($LexiconFile)) {
    $fields = $line.Trim().Split("`t")
    if ($fields.Length -ne 2) { continue }
    $frequency = 0
    if (-not [int]::TryParse($fields[1], [ref]$frequency)) { continue }
    if (-not $frequencies.ContainsKey($fields[0])) {
        $frequencies[$fields[0]] = $frequency
        $order.Add($fields[0])
    }
}
Write-Host "[context] $($frequencies.Count) words in the lexicon"

$keep = New-Object 'System.Collections.Generic.HashSet[string]'
$drop = New-Object 'System.Collections.Generic.HashSet[string]'
foreach ($raw in [System.IO.File]::ReadLines($FamiliesFile)) {
    $line = $raw.Trim()
    if ($line.Length -eq 0 -or $line.StartsWith("#")) { continue }
    $parts = $line.Split(" ", 2, [System.StringSplitOptions]::RemoveEmptyEntries)
    if ($parts.Length -ne 2) { continue }
    switch ($parts[0].ToUpperInvariant()) {
        "KEEP" { [void]$keep.Add($parts[1].Trim().ToLowerInvariant()) }
        "DROP" { [void]$drop.Add($parts[1].Trim().ToLowerInvariant()) }
    }
}
Write-Host "[context] curation: $($keep.Count) kept spellings, $($drop.Count) dropped entries"

$classes = New-Object 'System.Collections.Generic.Dictionary[string, System.Collections.Generic.List[string]]'
foreach ($word in $order) {
    if ($drop.Contains($word)) { continue }
    $key = Get-FoldedForm $word
    if (-not $classes.ContainsKey($key)) {
        $classes[$key] = New-Object 'System.Collections.Generic.List[string]'
    }
    $classes[$key].Add($word)
}

# A family is only worth shipping when at least two of its spellings are actually used.
$families = New-Object 'System.Collections.Generic.List[string[]]'
foreach ($key in ($classes.Keys | Sort-Object)) {
    $members = $classes[$key]
    if ($members.Count -lt 2) { continue }
    $ranked = $members | Sort-Object -Property @{ Expression = { $frequencies[$_] } } -Descending
    if ($frequencies[$ranked[0]] -lt $MinFamilyFrequency) { continue }
    if ($frequencies[$ranked[1]] -lt $MinMemberFrequency) { continue }
    $families.Add([string[]]$ranked)
}
Write-Host "[context] $($families.Count) ambiguous families"

# ---------------------------------------------------------------------------------------------
# 2. Count the corpus
# ---------------------------------------------------------------------------------------------

Add-Type -TypeDefinition @'
using System;
using System.Collections.Generic;
using System.Globalization;
using System.IO;
using System.IO.Compression;
using System.Text;

public static class ContextHarvester
{
    private static bool IsWordChar(char c)
    {
        return char.IsLetter(c) || char.IsDigit(c) || c == '\'' || c == '-';
    }

    private static bool IsSentenceEnd(char c)
    {
        return c == '.' || c == '!' || c == '?' || c == '\u2026' || c == ';' || c == ':';
    }

    /// <summary>
    /// Counts "previous word -> variant" for every family and writes the result as tab separated
    /// lines: predecessor, variant, count.
    /// </summary>
    public static int Run(
        string corpusPath,
        string familiesPath,
        string predecessorsPath,
        string outputPath,
        int maxPredecessors,
        int minPredecessorCount,
        int maxLines)
    {
        var familyMembers = new List<string>();
        var familySizes = new List<int>();

        foreach (var raw in File.ReadLines(familiesPath))
        {
            var line = raw;
            if (line.Length == 0 || line[0] == '#') continue;
            var members = line.Split('|');
            if (members.Length < 2) continue;
            familyMembers.Add(line);
            familySizes.Add(members.Length);
        }

        // variant -> (family, index inside the family)
        var index = new Dictionary<string, int[]>(StringComparer.Ordinal);
        for (var f = 0; f < familyMembers.Count; f++)
        {
            var members = familyMembers[f].Split('|');
            for (var v = 0; v < members.Length; v++)
            {
                index[members[v]] = new[] { f, v };
            }
        }

        var allowed = new HashSet<string>(StringComparer.Ordinal);
        foreach (var raw in File.ReadLines(predecessorsPath))
        {
            var line = raw.Trim();
            if (line.Length > 0) allowed.Add(line);
        }

        var counts = new List<Dictionary<string, int[]>>(familyMembers.Count);
        for (var f = 0; f < familyMembers.Count; f++)
        {
            counts.Add(new Dictionary<string, int[]>(StringComparer.Ordinal));
        }

        long tokens = 0;
        var lines = 0;

        using (var file = File.OpenRead(corpusPath))
        using (var gzip = new GZipStream(file, CompressionMode.Decompress))
        using (var reader = new StreamReader(gzip, new UTF8Encoding(false), false, 1 << 20))
        {
            string line;
            while ((line = reader.ReadLine()) != null)
            {
                if (maxLines > 0 && ++lines > maxLines) break;
                var previous = "^";
                var i = 0;
                var n = line.Length;
                while (i < n)
                {
                    while (i < n && !IsWordChar(line[i]))
                    {
                        if (IsSentenceEnd(line[i])) previous = "^";
                        i++;
                    }
                    var start = i;
                    while (i < n && IsWordChar(line[i])) i++;
                    if (i == start) break;
                    tokens++;

                    string token = line.Substring(start, i - start).ToLowerInvariant();
                    if (token.Length > 32)
                    {
                        previous = null;
                        continue;
                    }

                    int[] slot;
                    if (index.TryGetValue(token, out slot) && previous != null &&
                        (previous == "^" || allowed.Contains(previous)))
                    {
                        var bag = counts[slot[0]];
                        int[] values;
                        if (!bag.TryGetValue(previous, out values))
                        {
                            values = new int[familySizes[slot[0]]];
                            bag[previous] = values;
                        }
                        values[slot[1]]++;
                    }

                    previous = token;
                }
            }
        }

        using (var writer = new StreamWriter(outputPath, false, new UTF8Encoding(false)))
        {
            for (var f = 0; f < familyMembers.Count; f++)
            {
                var members = familyMembers[f].Split('|');
                var bag = counts[f];

                // Rank the predecessors by how much evidence they carry for this family.
                var ranked = new List<KeyValuePair<string, int[]>>(bag);
                ranked.Sort((a, b) =>
                {
                    var sa = Sum(a.Value);
                    var sb = Sum(b.Value);
                    if (sa != sb) return sb.CompareTo(sa);
                    return string.CompareOrdinal(a.Key, b.Key);
                });

                var written = 0;
                var buffer = new List<string>();
                foreach (var entry in ranked)
                {
                    if (written >= maxPredecessors) break;
                    if (Sum(entry.Value) < minPredecessorCount) continue;
                    written++;
                    for (var v = 0; v < members.Length; v++)
                    {
                        if (entry.Value[v] <= 0) continue;
                        buffer.Add(entry.Key + "\t" + members[v] + "\t" +
                                   entry.Value[v].ToString(CultureInfo.InvariantCulture));
                    }
                }

                if (buffer.Count == 0) continue;
                buffer.Sort(StringComparer.Ordinal);
                foreach (var text in buffer) writer.WriteLine(text);
            }
        }

        Console.WriteLine("[context] " + tokens.ToString("N0", CultureInfo.InvariantCulture) + " tokens scanned");
        return lines;
    }

    private static int Sum(int[] values)
    {
        var total = 0;
        for (var i = 0; i < values.Length; i++) total += values[i];
        return total;
    }
}
'@

$staging = Join-Path ([System.IO.Path]::GetTempPath()) ("expansor-context-" + [guid]::NewGuid().ToString("N"))
New-Item -ItemType Directory -Path $staging | Out-Null

$familyPath = Join-Path $staging "families.txt"
$predecessorPath = Join-Path $staging "predecessors.txt"
$countsPath = Join-Path $staging "counts.txt"

$familyLines = New-Object System.Collections.Generic.List[string]
foreach ($family in $families) { $familyLines.Add(($family -join "|")) }
[System.IO.File]::WriteAllLines($familyPath, $familyLines, (New-Object System.Text.UTF8Encoding($false)))

# Predecessors: the most frequent words of the lexicon (the asset is frequency ordered), plus the
# curated spellings, so a function word is never missing because of a tie at the cut-off.
$predecessors = New-Object 'System.Collections.Generic.List[string]'
$seen = New-Object 'System.Collections.Generic.HashSet[string]'
foreach ($word in $order) {
    if ($predecessors.Count -ge $PredecessorVocabulary) { break }
    if ($seen.Add($word)) { $predecessors.Add($word) }
}
foreach ($word in $keep) {
    if ($frequencies.ContainsKey($word) -and $seen.Add($word)) { $predecessors.Add($word) }
}
[System.IO.File]::WriteAllLines($predecessorPath, $predecessors, (New-Object System.Text.UTF8Encoding($false)))

Write-Host "[context] scanning $corpusPath (this is the slow part)"
[void][ContextHarvester]::Run(
    $corpusPath,
    $familyPath,
    $predecessorPath,
    $countsPath,
    $MaxPredecessors,
    $MinPredecessorCount,
    $MaxLines
)

# ---------------------------------------------------------------------------------------------
# 3. Write the asset
# ---------------------------------------------------------------------------------------------

if (-not (Test-Path $OutDir)) { New-Item -ItemType Directory -Path $OutDir | Out-Null }
$outputPath = Join-Path $OutDir "pt_br_context.txt"

$emitted = New-Object System.Collections.Generic.List[string]
$emitted.Add("# Expansor - contexto das palavras ambiguas do pt-BR")
$emitted.Add("# Gerado por tools/build-context.ps1 a partir do lexico + curadoria + corpus OPUS.")
$emitted.Add("# NAO EDITE A MAO: edite tools/context-families.txt e rode o script de novo.")
$emitted.Add("")

$countLines = @{}
foreach ($line in [System.IO.File]::ReadLines($countsPath)) {
    $fields = $line.Split("`t")
    if ($fields.Length -ne 3) { continue }
    $variant = $fields[1]
    if (-not $countLines.ContainsKey($variant)) { $countLines[$variant] = New-Object System.Collections.Generic.List[string] }
    $countLines[$variant].Add($line)
}

# Each family is written with its own counts right after it, so the file reads as one block per
# family and the loader can decide a family without scanning the whole asset.
foreach ($family in $families) {
    $emitted.Add("FAMILY`t" + ($family -join "|"))
    foreach ($member in $family) {
        if ($keep.Contains($member)) { $emitted.Add("KEEP`t$member") }
    }
    $lines = New-Object System.Collections.Generic.List[string]
    foreach ($member in $family) {
        if ($countLines.ContainsKey($member)) { $lines.AddRange($countLines[$member]) }
    }
    $lines.Sort([System.StringComparer]::Ordinal)
    foreach ($line in $lines) { $emitted.Add($line) }
    $emitted.Add("")
}

# LF, like every other asset of the project: WriteAllLines would use the Windows CRLF.
[System.IO.File]::WriteAllText($outputPath, ($emitted -join "`n") + "`n", (New-Object System.Text.UTF8Encoding($false)))
Remove-Item -Recurse -Force $staging

$size = (Get-Item $outputPath).Length
Write-Host ("[context] wrote {0} ({1:N0} bytes, {2:N0} lines)" -f $outputPath, $size, $emitted.Count)
