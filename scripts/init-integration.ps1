# Create local-only integration configuration. Does not start or delete containers.
$ErrorActionPreference = 'Stop'
$root = Split-Path -Parent $PSScriptRoot
$envFile = Join-Path $root '.env.integration'
$keyDir = Join-Path $root 'local-keys/integration'
$privateKey = Join-Path $keyDir 'private.pem'
$publicKey = Join-Path $keyDir 'public.pem'
if (Test-Path -LiteralPath $envFile) {
    throw '.env.integration already exists. Keep it to preserve existing database/broker credentials.'
}
$openssl = (Get-Command openssl -ErrorAction SilentlyContinue).Source
if (-not $openssl) {
    $openssl = Join-Path $env:ProgramFiles 'Git/usr/bin/openssl.exe'
}
if (-not (Test-Path -LiteralPath $openssl)) {
    throw 'OpenSSL not found. Install Git for Windows or use an existing local OpenSSL installation.'
}
if ((Test-Path -LiteralPath $privateKey) -xor (Test-Path -LiteralPath $publicKey)) {
    throw 'Only one integration RSA key exists. Review the key files instead of overwriting them.'
}
if (-not (Test-Path -LiteralPath $privateKey)) {
    New-Item -ItemType Directory -Path $keyDir -Force | Out-Null
    & $openssl genpkey -algorithm RSA -out $privateKey -pkeyopt rsa_keygen_bits:2048
    if ($LASTEXITCODE -ne 0) { throw 'RSA private key generation failed.' }
    & $openssl pkey -in $privateKey -pubout -out $publicKey
    if ($LASTEXITCODE -ne 0) { throw 'RSA public key generation failed.' }
}

# Write the complete configuration in one operation. Do not depend on parsing
# the example's line endings or PowerShell's automatic regex match state.
$config = [ordered]@{
    AUTH_DB_USER = 'watway_auth'
    AUTH_DB_PASSWORD = ''
    STATION_DB_USER = 'watway_station'
    STATION_DB_PASSWORD = ''
    RESERVATION_DB_USER = 'watway_reservation'
    RESERVATION_DB_PASSWORD = ''
    CHARGING_DB_USER = 'watway_charging'
    CHARGING_DB_PASSWORD = ''
    BILLING_DB_USER = 'watway_billing'
    BILLING_DB_PASSWORD = ''
    RABBITMQ_USERNAME = 'watway_rabbit'
    RABBITMQ_PASSWORD = ''
    RESERVATION_TO_STATION_KEY = ''
    CHARGING_TO_RESERVATION_KEY = ''
    JWT_PUBLIC_KEY_PATH = './local-keys/integration/public.pem'
    JWT_PRIVATE_KEY_PATH = './local-keys/integration/private.pem'
    FRONTEND_ORIGIN = 'http://localhost:5173'
}
$secretNames = @(
    'AUTH_DB_PASSWORD','STATION_DB_PASSWORD','RESERVATION_DB_PASSWORD',
    'CHARGING_DB_PASSWORD','BILLING_DB_PASSWORD','RABBITMQ_PASSWORD',
    'RESERVATION_TO_STATION_KEY','CHARGING_TO_RESERVATION_KEY'
)
$rng = [System.Security.Cryptography.RandomNumberGenerator]::Create()
try {
    foreach ($name in $secretNames) {
        $bytes = New-Object byte[] 32
        $rng.GetBytes($bytes)
        $config[$name] = [BitConverter]::ToString($bytes).Replace('-', '').ToLowerInvariant()
        if ($config[$name] -notmatch '^[0-9a-f]{64}$') {
            throw "Secret generation failed for $name."
        }
    }
} finally {
    $rng.Dispose()
}

$lines = @(
    foreach ($entry in $config.GetEnumerator()) {
        '{0}={1}' -f $entry.Key, $entry.Value
    }
)
if ($lines.Count -ne 17) {
    throw 'Expected 17 integration configuration entries.'
}
$content = ($lines -join [Environment]::NewLine) + [Environment]::NewLine
[IO.File]::WriteAllText($envFile, $content, [System.Text.UTF8Encoding]::new($false))

# Fail rather than report success if any key or value was not written.
$written = [IO.File]::ReadAllLines($envFile)
if ($written.Length -ne $config.Count) {
    throw 'Incomplete integration configuration. Review the ignored local file.'
}
foreach ($entry in $config.GetEnumerator()) {
    if ($written -notcontains ('{0}={1}' -f $entry.Key, $entry.Value)) {
        throw "Integration configuration validation failed for $($entry.Key)."
    }
}
Write-Host "Local integration configuration created and verified: $($written.Length) entries."
Write-Host 'Secret values were not printed. Run docker compose --env-file .env.integration config --quiet.'
