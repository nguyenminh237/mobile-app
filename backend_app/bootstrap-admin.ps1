param(
    [switch]$Demo,
    [string]$Email
)
$ErrorActionPreference = 'Stop'
Push-Location $PSScriptRoot
$savedEnvironment = @{}
try {
    if ($Demo -and $Email) { throw 'Use -Demo OR -Email, not both.' }
    if (-not $Demo -and [string]::IsNullOrWhiteSpace($Email)) { throw 'Pass -Demo or -Email <registered-email>.' }
    if (-not (Test-Path -LiteralPath '.env')) { throw 'Configure backend .env first.' }
    foreach ($line in Get-Content -LiteralPath '.env') {
        if ($line.Trim() -eq '' -or $line.TrimStart().StartsWith('#')) { continue }
        if ($line -notmatch '^([A-Z][A-Z0-9_]*)=(.*)$') { throw 'Invalid .env entry.' }
        $envName = $Matches[1]; $envValue = $Matches[2]
        if (-not $savedEnvironment.ContainsKey($envName)) { $savedEnvironment[$envName] = [Environment]::GetEnvironmentVariable($envName, 'Process') }
        [Environment]::SetEnvironmentVariable($envName, $envValue, 'Process')
    }
    foreach ($envName in @('ADMIN_BOOTSTRAP_MODE','ADMIN_BOOTSTRAP_EMAIL','ADMIN_BOOTSTRAP_PASSWORD','ADMIN_BOOTSTRAP_CONFIRM')) {
        if (-not $savedEnvironment.ContainsKey($envName)) { $savedEnvironment[$envName] = [Environment]::GetEnvironmentVariable($envName, 'Process') }
    }
    $dbTarget = [Environment]::GetEnvironmentVariable('DB_URL', 'Process')
    if ($dbTarget -notmatch '^jdbc:mysql://(localhost|127\.0\.0\.1|\[::1\])(:[0-9]{1,5})?/[A-Za-z0-9_]+(\?[^#@]*)?$') {
        throw 'Admin bootstrap supports loopback MySQL only. No database was changed.'
    }
    if ($Demo) {
        $credentialPath = Join-Path $PSScriptRoot '.admin-demo.credentials.json'
        if (-not (Test-Path -LiteralPath $credentialPath)) {
            # Create a default ONCE for this machine; subsequent demo runs use the same password.
            # No universal password in source control and no credential output to the terminal.
            $randomBytes = New-Object byte[] 24
            $rng = [System.Security.Cryptography.RandomNumberGenerator]::Create()
            try { $rng.GetBytes($randomBytes) } finally { $rng.Dispose() }
            $credentials = @{ email = 'admin.demo@dacn2.local'; password = [Convert]::ToBase64String($randomBytes) }
            $json = $credentials | ConvertTo-Json
            [System.IO.File]::WriteAllText($credentialPath, $json, (New-Object System.Text.UTF8Encoding($false)))
        }
        $credentials = Get-Content -LiteralPath $credentialPath -Raw | ConvertFrom-Json
        $env:ADMIN_BOOTSTRAP_MODE = 'demo'
        $env:ADMIN_BOOTSTRAP_EMAIL = $credentials.email
        $env:ADMIN_BOOTSTRAP_PASSWORD = $credentials.password
    } else {
        $env:ADMIN_BOOTSTRAP_MODE = 'promote'
        $env:ADMIN_BOOTSTRAP_EMAIL = $Email.Trim().ToLowerInvariant()
        $env:ADMIN_BOOTSTRAP_PASSWORD = $null
    }
    $env:ADMIN_BOOTSTRAP_CONFIRM = 'LOCAL_ONLY'
    # No secrets in command-line arguments; .env values stay in the child process environment.
    & .\mvnw.cmd -B compile spring-boot:run '-Dapp.main-class=com.rinminh.backend_app.admin.tool.AdminBootstrapTool'
    if ($LASTEXITCODE -ne 0) { throw 'Bootstrap failed. Check MySQL is running and local .env is configured.' }
    if ($Demo) { Write-Host 'Demo credentials are saved in backend_app/.admin-demo.credentials.json. Open locally; do not share or commit.' }
} finally {
    foreach ($envName in $savedEnvironment.Keys) { [Environment]::SetEnvironmentVariable($envName, $savedEnvironment[$envName], 'Process') }
    Pop-Location
}
