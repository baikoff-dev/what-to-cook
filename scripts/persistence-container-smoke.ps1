[CmdletBinding()]
param(
    [int]$FrontendPort = 13001,
    [int]$BackendPort = 18081,
    [int]$PostgresPort = 15433,
    [int]$TimeoutSeconds = 180
)

$ErrorActionPreference = 'Stop'
Add-Type -AssemblyName System.Net.Http
$projectRoot = Split-Path -Parent $PSScriptRoot
$composeProject = "what-to-cook-persistence-smoke-$PID"
$previousFrontendPort = $env:FRONTEND_PORT
$previousBackendPort = $env:BACKEND_PORT
$previousPostgresPort = $env:POSTGRES_PORT
$isolatedStackCreated = $false

function Invoke-Compose {
    param([string[]]$Arguments)

    & docker compose --project-name $composeProject @Arguments
    if ($LASTEXITCODE -ne 0) {
        throw "Docker Compose завершился с кодом ${LASTEXITCODE}: $($Arguments -join ' ')"
    }
}

function Wait-ForFrontend {
    param([string]$BaseUrl)

    $deadline = (Get-Date).AddSeconds($TimeoutSeconds)
    $lastError = $null

    do {
        try {
            $response = Invoke-WebRequest -Uri $BaseUrl -UseBasicParsing -TimeoutSec 5
            if ($response.StatusCode -eq 200) {
                return
            }
        }
        catch {
            $lastError = $_.Exception.Message
        }

        Start-Sleep -Seconds 2
    } while ((Get-Date) -lt $deadline)

    Invoke-Compose -Arguments @('logs', 'postgres', 'backend', 'frontend')
    throw "Полный стек не стал доступен за $TimeoutSeconds секунд. Последняя ошибка: $lastError"
}

function New-RecipeRequest {
    param($Options)

    return @{
        version = 0
        nameRu = 'Рецепт проверки сохранности'
        nameEn = 'Persistence smoke recipe'
        description = 'Создан автоматической проверкой Docker volumes'
        servings = 2
        preparationMinutes = 5
        cookingMinutes = 10
        difficulty = 'EASY'
        status = 'UNTESTED'
        cuisineId = $Options.cuisines[0].id
        origin = 'PERSONAL'
        sourceName = 'Контейнерный smoke-тест'
        sourceUrl = 'https://example.com/persistence-smoke'
        videoUrl = ''
        personalNotes = 'Удаляется вместе с изолированным тестовым volume'
        equipmentIds = @($Options.equipment[0].id)
        cookingMethodIds = @($Options.cookingMethods[0].id)
        ingredients = @(
            @{
                name = 'Тестовый ингредиент сохранности'
                amount = 100
                unit = 'GRAM'
                optional = $false
            }
        )
        substitutions = @()
        steps = @(
            @{
                id = $null
                instruction = 'Проверить сохранность рецепта после пересоздания контейнеров.'
            }
        )
    }
}

function Send-RecipeJson {
    param(
        [string]$Uri,
        [string]$Method,
        $Recipe
    )

    $json = $Recipe | ConvertTo-Json -Depth 10
    $body = [Text.Encoding]::UTF8.GetBytes($json)
    return Invoke-RestMethod `
        -Uri $Uri `
        -Method $Method `
        -ContentType 'application/json; charset=utf-8' `
        -Body $body `
        -TimeoutSec 15
}

function Send-CoverImage {
    param(
        [string]$Uri,
        $Recipe,
        [byte[]]$Image
    )

    $boundary = "----WhatToCookPersistenceBoundary$PID"
    $newLine = "`r`n"
    $stream = New-Object IO.MemoryStream

    try {
        $recipeJson = $Recipe | ConvertTo-Json -Depth 10
        $recipeHeader = "--$boundary$newLine" `
            + "Content-Disposition: form-data; name=`"recipe`"$newLine" `
            + "Content-Type: application/json; charset=UTF-8$newLine$newLine"
        $recipeHeaderBytes = [Text.Encoding]::UTF8.GetBytes($recipeHeader)
        $stream.Write($recipeHeaderBytes, 0, $recipeHeaderBytes.Length)
        $recipeBytes = [Text.Encoding]::UTF8.GetBytes($recipeJson)
        $stream.Write($recipeBytes, 0, $recipeBytes.Length)

        $imageHeader = "$newLine--$boundary$newLine" `
            + "Content-Disposition: form-data; name=`"mainImage`"; filename=`"persistence.png`"$newLine" `
            + "Content-Type: image/png$newLine$newLine"
        $imageHeaderBytes = [Text.Encoding]::UTF8.GetBytes($imageHeader)
        $stream.Write($imageHeaderBytes, 0, $imageHeaderBytes.Length)
        $stream.Write($Image, 0, $Image.Length)

        $endingBytes = [Text.Encoding]::UTF8.GetBytes("$newLine--$boundary--$newLine")
        $stream.Write($endingBytes, 0, $endingBytes.Length)

        return Invoke-RestMethod `
            -Uri $Uri `
            -Method Put `
            -ContentType "multipart/form-data; boundary=$boundary" `
            -Body $stream.ToArray() `
            -TimeoutSec 15
    }
    finally {
        $stream.Dispose()
    }
}

function Get-Utf8Json {
    param([string]$Uri)

    $client = New-Object Net.Http.HttpClient

    try {
        $response = $client.GetAsync($Uri).GetAwaiter().GetResult()
        if (-not $response.IsSuccessStatusCode) {
            throw "$Uri вернул HTTP $([int]$response.StatusCode)."
        }

        $bytes = $response.Content.ReadAsByteArrayAsync().GetAwaiter().GetResult()
        $json = [Text.Encoding]::UTF8.GetString($bytes)
        return $json | ConvertFrom-Json
    }
    finally {
        $client.Dispose()
    }
}

function Assert-PersistedRecipe {
    param(
        [string]$BaseUrl,
        [long]$RecipeId,
        [string]$CoverUrl
    )

    $recipe = Get-Utf8Json -Uri "$BaseUrl/api/recipes/$RecipeId/edit"
    if ($recipe.nameRu -ne 'Рецепт проверки сохранности') {
        throw "После пересоздания контейнеров ожидалось имя 'Рецепт проверки сохранности', но получено '$($recipe.nameRu)'."
    }
    if ($recipe.mainImageUrl -ne $CoverUrl) {
        throw 'После пересоздания контейнеров рецепт потерял ссылку на обложку.'
    }

    $coverResponse = Invoke-WebRequest `
        -Uri "$BaseUrl$CoverUrl" `
        -UseBasicParsing `
        -TimeoutSec 15
    if ($coverResponse.StatusCode -ne 200 `
            -or $coverResponse.Headers['Content-Type'] -notmatch '^image/') {
        throw 'После пересоздания контейнеров файл обложки недоступен.'
    }
}

Push-Location $projectRoot

try {
    $env:FRONTEND_PORT = [string]$FrontendPort
    $env:BACKEND_PORT = [string]$BackendPort
    $env:POSTGRES_PORT = [string]$PostgresPort

    $configJson = & docker compose --project-name $composeProject config --format json
    if ($LASTEXITCODE -ne 0) {
        throw 'Не удалось прочитать нормализованную Docker Compose конфигурацию.'
    }
    $config = $configJson | ConvertFrom-Json
    $publishedPostgresPort = [int]$config.services.postgres.ports[0].published
    if ($publishedPostgresPort -ne $PostgresPort) {
        throw "Ожидался изолированный порт PostgreSQL $PostgresPort, но Compose публикует $publishedPostgresPort."
    }

    $isolatedStackCreated = $true
    Invoke-Compose -Arguments @('up', '--build', '--detach', 'postgres', 'backend', 'frontend')

    $baseUrl = "http://localhost:$FrontendPort"
    Wait-ForFrontend -BaseUrl $baseUrl

    $options = Invoke-RestMethod -Uri "$baseUrl/api/recipes/form-options" -TimeoutSec 15
    $recipeRequest = New-RecipeRequest -Options $options
    $created = Send-RecipeJson `
        -Uri "$baseUrl/api/recipes" `
        -Method Post `
        -Recipe $recipeRequest
    $recipeId = [long]$created.id
    if ($recipeId -le 0) {
        throw 'API не вернул идентификатор созданного рецепта.'
    }

    $editableRecipe = Invoke-RestMethod `
        -Uri "$baseUrl/api/recipes/$recipeId/edit" `
        -TimeoutSec 15
    $recipeRequest.version = $editableRecipe.version
    $recipeRequest.steps[0].id = $editableRecipe.steps[0].id

    $png = [Convert]::FromBase64String(
        'iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mNk+A8AAQUBAScY42YAAAAASUVORK5CYII='
    )
    Send-CoverImage `
        -Uri "$baseUrl/api/recipes/$recipeId" `
        -Recipe $recipeRequest `
        -Image $png | Out-Null

    $recipeWithCover = Invoke-RestMethod `
        -Uri "$baseUrl/api/recipes/$recipeId/edit" `
        -TimeoutSec 15
    $coverUrl = [string]$recipeWithCover.mainImageUrl
    if (-not $coverUrl.StartsWith("/user-images/recipes/$recipeId/")) {
        throw 'API не сохранил пользовательскую обложку рецепта.'
    }

    Invoke-Compose -Arguments @('down', '--remove-orphans')
    $isolatedStackCreated = $false

    $isolatedStackCreated = $true
    Invoke-Compose -Arguments @('up', '--detach', 'postgres', 'backend', 'frontend')
    Wait-ForFrontend -BaseUrl $baseUrl

    Assert-PersistedRecipe `
        -BaseUrl $baseUrl `
        -RecipeId $recipeId `
        -CoverUrl $coverUrl

    Write-Output 'Данные PostgreSQL и пользовательская обложка сохранились после пересоздания контейнеров.'
}
finally {
    if ($isolatedStackCreated) {
        & docker compose --project-name $composeProject down --volumes --remove-orphans | Out-Null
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

    if ($null -eq $previousPostgresPort) {
        Remove-Item Env:POSTGRES_PORT -ErrorAction SilentlyContinue
    }
    else {
        $env:POSTGRES_PORT = $previousPostgresPort
    }

    Pop-Location
}
