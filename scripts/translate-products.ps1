[CmdletBinding()]
param(
    [ValidateRange(1, 100000)] [int]$MaxProducts = 100,
    [ValidateRange(1, 16)] [int]$BatchSize = 8,
    [ValidateRange(1, 600)] [int]$TimeoutSeconds = 180
)

$ErrorActionPreference = 'Stop'
$projectRoot = Split-Path -Parent $PSScriptRoot

# Отдельный не-веб запуск: не занимает порт приложения и не запускает Telegram.
# Настройки подключения к БД берутся из обычной конфигурации Spring Boot.
$runArguments = @(
    '--spring.main.web-application-type=none',
    '--app.telegram.enabled=false',
    '--app.food-assistant.enabled=false',
    '--app.nutrition.import.enabled=false',
    '--app.nutrition.translation.enabled=true',
    "--app.nutrition.translation.max-products=$MaxProducts",
    "--app.nutrition.translation.batch-size=$BatchSize",
    "--app.nutrition.translation.request-timeout=${TimeoutSeconds}s"
) -join ' '

Push-Location $projectRoot
$previousConsoleEncoding = [Console]::OutputEncoding
try {
    [Console]::OutputEncoding = [System.Text.UTF8Encoding]::new($false)
    Write-Output "Запуск русификации: до $MaxProducts продуктов, пакет $BatchSize. Готовые переводы пропускаются."
    & .\mvnw.cmd spring-boot:run "-Dspring-boot.run.arguments=$runArguments"
    $jobExitCode = $LASTEXITCODE
}
finally {
    [Console]::OutputEncoding = $previousConsoleEncoding
    Pop-Location
}
exit $jobExitCode
