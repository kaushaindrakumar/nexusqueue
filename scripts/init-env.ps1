$ErrorActionPreference = 'Stop'
$Root = Split-Path -Parent $PSScriptRoot
$Target = Join-Path $Root '.env'
if (Test-Path -LiteralPath $Target) { throw '.env already exists' }

function New-NexusSecret {
    $Bytes = New-Object byte[] 32
    $Random = [Security.Cryptography.RandomNumberGenerator]::Create()
    try { $Random.GetBytes($Bytes) } finally { $Random.Dispose() }
    [Convert]::ToBase64String($Bytes)
}

$Db = New-NexusSecret
$Jwt = New-NexusSecret
$Grafana = New-NexusSecret
$Content = @"
NEXUS_DB_PASSWORD=$Db
NEXUS_JWT_SECRET=$Jwt
NEXUS_GRAFANA_PASSWORD=$Grafana
NEXUS_ADMIN_EMAIL=
NEXUS_ADMIN_PASSWORD=
NEXUS_DEMO_ENABLED=false
NEXUS_WORKER_REPLICAS=1
"@
$Stream = [IO.File]::Open($Target, [IO.FileMode]::CreateNew)
try {
    $Bytes = [Text.UTF8Encoding]::new($false).GetBytes($Content)
    $Stream.Write($Bytes, 0, $Bytes.Length)
} finally { $Stream.Dispose() }
Write-Output 'Created .env with generated local secrets.'
