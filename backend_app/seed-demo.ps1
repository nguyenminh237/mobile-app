param(
    [Parameter(Mandatory = $true)][ValidateLength(1, 254)][string]$Email
)

$ErrorActionPreference = 'Stop'
$Email = $Email.Trim().ToLowerInvariant()
if ([string]::IsNullOrWhiteSpace($Email)) { throw 'Enter the email of a local demo account.' }

Push-Location $PSScriptRoot
$previousEncoding = $OutputEncoding
try {
    # Hex avoids quoting email input in SQL. The MySQL client uses the container's credentials.
    $emailHex = [BitConverter]::ToString([Text.Encoding]::UTF8.GetBytes($Email)).Replace('-', '')
    $sql = [IO.File]::ReadAllText((Join-Path $PSScriptRoot 'demo-data.sql'))
    $OutputEncoding = [Text.UTF8Encoding]::new($false)
    $result = "SET @demo_email = CONVERT(0x$emailHex USING utf8mb4);`n$sql" |
        docker compose exec -T mysql sh -c 'set -f; IFS=; MYSQL_PWD=$MYSQL_PASSWORD exec mysql -h 127.0.0.1 --user=$MYSQL_USER --database=$MYSQL_DATABASE --default-character-set=utf8mb4 --batch --skip-column-names'
    if ($LASTEXITCODE -ne 0) { throw 'Seed failed. Check that the local MySQL container is running and backend migrations have completed.' }
    switch ($result) {
        'SEEDED' { Write-Output 'Demo data added. Refresh the app to see it.' }
        'HAS_DATA' { Write-Output 'This account already has financial records. No data was added.' }
        'WALLET_CONFLICT' { throw 'A wallet with a demo name is closed or has a different kind. Choose a fresh demo account.' }
        'NO_ACCOUNT' { throw 'No account with this email exists in the local database. Register it in the app first.' }
        default { throw 'Demo seed finished without a recognized status.' }
    }
} finally {
    $OutputEncoding = $previousEncoding
    Pop-Location
}
