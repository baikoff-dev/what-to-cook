[CmdletBinding()]
param(
    [int]$Port = 18080,
    [int]$TimeoutSeconds = 120
)

$ErrorActionPreference = 'Stop'
$projectRoot = Split-Path -Parent $PSScriptRoot
$previousBackendPort = $env:BACKEND_PORT
$backendStarted = $false

Push-Location $projectRoot

try {
    $env:BACKEND_PORT = [string]$Port

    docker compose up --build --detach postgres backend
    if ($LASTEXITCODE -ne 0) {
        throw 'Не удалось запустить сервисы postgres и backend через Docker Compose.'
    }
    $backendStarted = $true

    $catalogUrl = "http://localhost:$Port/api/recipes"
    $deadline = (Get-Date).AddSeconds($TimeoutSeconds)
    $lastError = $null

    do {
        try {
            $response = Invoke-WebRequest -Uri $catalogUrl -UseBasicParsing -TimeoutSec 5
            if ($response.StatusCode -eq 200) {
                Write-Output "Backend-контейнер готов: $catalogUrl вернул HTTP 200."
                exit 0
            }
        }
        catch {
            $lastError = $_.Exception.Message
        }

        Start-Sleep -Seconds 2
    } while ((Get-Date) -lt $deadline)

    docker compose logs backend
    throw "Backend не стал доступен за $TimeoutSeconds секунд. Последняя ошибка: $lastError"
}
finally {
    if ($backendStarted) {
        docker compose stop backend | Out-Null
    }

    if ($null -eq $previousBackendPort) {
        Remove-Item Env:BACKEND_PORT -ErrorAction SilentlyContinue
    }
    else {
        $env:BACKEND_PORT = $previousBackendPort
    }

    Pop-Location
}
