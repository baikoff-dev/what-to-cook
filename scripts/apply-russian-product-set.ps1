[CmdletBinding()]
param()

$ErrorActionPreference = 'Stop'
$projectRoot = Split-Path -Parent $PSScriptRoot
$previousConsoleEncoding = [Console]::OutputEncoding
$runArguments = @(
    '--spring.main.web-application-type=none',
    '--app.telegram.enabled=false',
    '--app.food-assistant.enabled=false',
    '--app.nutrition.import.enabled=false',
    '--app.nutrition.translation.enabled=false',
    '--app.nutrition.curated-translation.enabled=true',
    '--app.nutrition.curated-translation.location=classpath:nutrition/products-ru-basic-v1.json'
) -join ' '

Push-Location $projectRoot
try {
    [Console]::OutputEncoding = [System.Text.UTF8Encoding]::new($false)
    Write-Output 'Применяется русский набор проекта. Исходные продукты и КБЖУ не изменяются.'
    & .\mvnw.cmd spring-boot:run "-Dspring-boot.run.arguments=$runArguments"
    $jobExitCode = $LASTEXITCODE
}
finally {
    [Console]::OutputEncoding = $previousConsoleEncoding
    Pop-Location
}
exit $jobExitCode
