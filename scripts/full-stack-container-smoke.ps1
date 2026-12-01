[CmdletBinding()]
param(
    [int]$FrontendPort = 13000,
    [int]$BackendPort = 18080,
    [int]$TimeoutSeconds = 180
)

$ErrorActionPreference = 'Stop'
$projectRoot = Split-Path -Parent $PSScriptRoot
$previousFrontendPort = $env:FRONTEND_PORT
$previousBackendPort = $env:BACKEND_PORT
$servicesStarted = $false

function Assert-Http200 {
    param(
        [string]$Uri,
        [string]$Description
    )

    $response = Invoke-WebRequest -Uri $Uri -UseBasicParsing -TimeoutSec 10
    if ($response.StatusCode -ne 200) {
        throw "$Description вернул HTTP $($response.StatusCode) вместо 200."
    }

    return $response
}

Push-Location $projectRoot

try {
    $env:FRONTEND_PORT = [string]$FrontendPort
    $env:BACKEND_PORT = [string]$BackendPort

    docker compose up --build --detach postgres backend frontend
    if ($LASTEXITCODE -ne 0) {
        throw 'Не удалось запустить полный стек через Docker Compose.'
    }
    $servicesStarted = $true

    $baseUrl = "http://localhost:$FrontendPort"
    $deadline = (Get-Date).AddSeconds($TimeoutSeconds)
    $lastError = $null
    $homeResponse = $null

    do {
        try {
            $homeResponse = Assert-Http200 -Uri $baseUrl -Description 'Главная страница React'
            break
        }
        catch {
            $lastError = $_.Exception.Message
        }

        Start-Sleep -Seconds 2
    } while ((Get-Date) -lt $deadline)

    if ($null -eq $homeResponse) {
        docker compose logs frontend backend
        throw "Frontend не стал доступен за $TimeoutSeconds секунд. Последняя ошибка: $lastError"
    }

    if ($homeResponse.Content -notmatch '<div id="root">') {
        throw 'Главная страница не содержит корневой элемент React.'
    }

    $routeResponse = Assert-Http200 `
        -Uri "$baseUrl/recipes/1" `
        -Description 'Прямой React-маршрут /recipes/1'
    if ($routeResponse.Content -notmatch '<div id="root">') {
        throw 'Прямой React-маршрут не вернул index.html приложения.'
    }

    $apiResponse = Assert-Http200 `
        -Uri "$baseUrl/api/recipes" `
        -Description 'REST API через frontend'
    if ($apiResponse.Headers['Content-Type'] -notmatch 'application/json') {
        throw 'Путь /api не был проксирован в backend как JSON API.'
    }

    $imageResponse = Assert-Http200 `
        -Uri "$baseUrl/images/recipes/classic/shakshuka.jpg" `
        -Description 'Встроенное изображение через frontend'
    if ($imageResponse.Headers['Content-Type'] -notmatch '^image/') {
        throw 'Путь /images не был проксирован в backend как изображение.'
    }

    try {
        Invoke-WebRequest `
            -Uri "$baseUrl/user-images/missing-smoke-image.jpg" `
            -UseBasicParsing `
            -TimeoutSec 10 | Out-Null
        throw 'Отсутствующее пользовательское изображение неожиданно вернуло успешный ответ.'
    }
    catch {
        $statusCode = $_.Exception.Response.StatusCode.value__
        if ($statusCode -ne 404) {
            throw
        }
    }

    Write-Output "Полный стек готов: React, маршруты, API и изображения доступны через $baseUrl."
}
finally {
    if ($servicesStarted) {
        docker compose stop frontend backend | Out-Null
    }

    if ($null -eq $previousFrontendPort) {
        Remove-Item Env:FRONTEND_PORT -ErrorAction SilentlyContinue
    }
    else {
        $env:FRONTEND_PORT = $previousFrontendPort
    }

    if ($null -eq $previousBackendPort) {
        Remove-Item Env:BACKEND_PORT -ErrorAction SilentlyContinue
    }
    else {
        $env:BACKEND_PORT = $previousBackendPort
    }

    Pop-Location
}
