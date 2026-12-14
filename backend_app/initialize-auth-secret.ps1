$ErrorActionPreference = 'Stop'
$envPath = Join-Path $PSScriptRoot '.env'
if (-not (Test-Path -LiteralPath $envPath)) {
    throw 'Create .env from .env.example and configure the database first.'
}
$content = [IO.File]::ReadAllText($envPath)
$pattern = '(?m)^JWT_SECRET_BASE64=([^\r\n]*)\r?$'
$entries = [regex]::Matches($content, $pattern)
if ($entries.Count -gt 1) { throw 'Duplicate JWT_SECRET_BASE64 entries; keep exactly one in .env.' }
if ($entries.Count -eq 1) {
    $existing = $entries[0].Groups[1].Value
    if (-not [string]::IsNullOrWhiteSpace($existing) -and -not $existing.StartsWith('replace_with_')) {
        try { $valid = [Convert]::FromBase64String($existing).Length -ge 32 } catch { $valid = $false }
        if (-not $valid) { throw 'Existing JWT_SECRET_BASE64 is invalid. Correct it manually; no value was overwritten.' }
        Write-Output 'Existing JWT signing secret preserved; value hidden.'
        exit 0
    }
}
$rng = [System.Security.Cryptography.RandomNumberGenerator]::Create()
try {
    $bytes = New-Object byte[] 32
    $rng.GetBytes($bytes)
    $entry = 'JWT_SECRET_BASE64=' + [Convert]::ToBase64String($bytes)
} finally { $rng.Dispose() }
if ($entries.Count -eq 1) {
    $content = [regex]::Replace($content, $pattern, $entry)
} else {
    $content = $content.TrimEnd("`r", "`n") + "`r`n" + $entry + "`r`n"
}
[IO.File]::WriteAllText($envPath, $content, (New-Object Text.UTF8Encoding($false)))
Write-Output 'Local JWT signing secret generated in ignored .env; value hidden.'
