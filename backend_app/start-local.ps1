param(
    [switch]$DatabaseOnly,
    [ValidateRange(1, 65535)][int]$Port = 8080
)
$ErrorActionPreference = 'Stop'
Push-Location $PSScriptRoot
try {
    if (-not (Test-Path -LiteralPath '.env')) {
        throw 'Copy .env.example to .env and replace local password placeholders first.'
    }
    # Read plain KEY=value entries; never evaluate file contents as PowerShell code.
    foreach ($line in Get-Content -LiteralPath '.env') {
        if ($line.Trim() -eq '' -or $line.TrimStart().StartsWith('#')) { continue }
        if ($line -notmatch '^([A-Z][A-Z0-9_]*)=(.*)$') { throw 'Invalid .env entry; use KEY=value.' }
        [Environment]::SetEnvironmentVariable($Matches[1], $Matches[2], 'Process')
    }
    foreach ($name in @('MYSQL_ROOT_PASSWORD', 'DB_USERNAME', 'DB_PASSWORD', 'DB_URL')) {
        $value = [Environment]::GetEnvironmentVariable($name, 'Process')
        if ([string]::IsNullOrWhiteSpace($value) -or $value.StartsWith('replace_with_')) {
            throw "Set a local value for $name in .env."
        }
    }
    if (-not $DatabaseOnly) {
        $jwtValue = [Environment]::GetEnvironmentVariable('JWT_SECRET_BASE64', 'Process')
        if ([string]::IsNullOrWhiteSpace($jwtValue) -or $jwtValue.StartsWith('replace_with_')) {
            throw 'Set JWT_SECRET_BASE64 in .env. Use at least 32 random bytes encoded as Base64; do not share the value.'
        }
        # Explicit -Port wins; otherwise honor SERVER_PORT from .env/process or default to 8080.
        $effectivePort = $Port
        $configuredPort = [Environment]::GetEnvironmentVariable('SERVER_PORT', 'Process')
        if (-not $PSBoundParameters.ContainsKey('Port') -and -not [string]::IsNullOrWhiteSpace($configuredPort)) {
            if (-not [int]::TryParse($configuredPort, [ref]$effectivePort) -or $effectivePort -lt 1 -or $effectivePort -gt 65535) {
                throw 'SERVER_PORT must be an integer between 1 and 65535, or pass -Port explicitly.'
            }
        }
        $listeners = [System.Net.NetworkInformation.IPGlobalProperties]::GetIPGlobalProperties().GetActiveTcpListeners()
        if ($listeners | Where-Object { $_.Port -eq $effectivePort }) {
            throw "Port $effectivePort is already in use. Stop the previous backend with Ctrl+C in its terminal, or run .\start-local.ps1 -Port <free-port> (for example 8081). No process was stopped."
        }
    }
    docker compose up -d --wait mysql
    if ($LASTEXITCODE -ne 0) { throw 'MySQL startup failed. Check Docker Desktop and Compose.' }
    if (-not $DatabaseOnly) {
        Write-Host "Starting backend on port $effectivePort. Swagger: http://localhost:$effectivePort/swagger-ui/index.html"
        & .\mvnw.cmd spring-boot:run "-Dspring-boot.run.arguments=--server.port=$effectivePort"
        if ($LASTEXITCODE -ne 0) { throw 'Spring Boot startup failed.' }
    }
} finally {
    Pop-Location
}
