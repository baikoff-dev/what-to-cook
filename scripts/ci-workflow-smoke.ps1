[CmdletBinding()]
param()

$ErrorActionPreference = 'Stop'
$projectRoot = Split-Path -Parent $PSScriptRoot
$workflowPath = Join-Path $projectRoot '.github/workflows/ci.yml'

function Assert-WorkflowContains {
    param(
        [string]$Content,
        [string]$Pattern,
        [string]$Description
    )

    if ($Content -notmatch $Pattern) {
        throw "CI workflow не выполняет требование: $Description."
    }
}

if (-not (Test-Path -LiteralPath $workflowPath -PathType Leaf)) {
    throw "CI workflow не найден: $workflowPath"
}

$workflow = Get-Content -Raw -Encoding UTF8 -LiteralPath $workflowPath

$requirements = @(
    @{ Pattern = '(?m)^permissions:\s*$'; Description = 'явно ограничивает разрешения GitHub token' },
    @{ Pattern = '(?m)^\s+contents:\s+read\s*$'; Description = 'разрешает только чтение содержимого репозитория' },
    @{ Pattern = '(?m)^\s+push:\s*$'; Description = 'запускается при push' },
    @{ Pattern = '(?m)^\s+pull_request:\s*$'; Description = 'запускается для pull request' },
    @{ Pattern = '(?m)^\s+workflow_dispatch:\s*$'; Description = 'поддерживает ручной запуск' },
    @{ Pattern = '(?m)^concurrency:\s*$'; Description = 'управляет конкурирующими запусками' },
    @{ Pattern = '(?m)^\s+cancel-in-progress:\s+true\s*$'; Description = 'отменяет устаревший запуск для той же ветки или PR' },
    @{ Pattern = '(?m)^\s{2}backend:\s*$'; Description = 'содержит отдельное задание backend' },
    @{ Pattern = '(?m)^\s{2}frontend:\s*$'; Description = 'содержит отдельное задание frontend' },
    @{ Pattern = '(?m)^\s{2}containers:\s*$'; Description = 'содержит отдельное задание контейнерной проверки' },
    @{ Pattern = 'java-version:\s+[''\"]?21[''\"]?'; Description = 'проверяет backend на Java 21' },
    @{ Pattern = 'cache:\s+[''\"]?maven[''\"]?'; Description = 'кэширует зависимости Maven' },
    @{ Pattern = 'run:\s+\./mvnw\s+--batch-mode\s+test'; Description = 'запускает полный набор backend-тестов через Maven Wrapper' },
    @{ Pattern = 'node-version:\s+[''\"]?24[''\"]?'; Description = 'проверяет frontend на Node.js 24' },
    @{ Pattern = 'cache:\s+[''\"]?npm[''\"]?'; Description = 'кэширует зависимости npm' },
    @{ Pattern = 'cache-dependency-path:\s+frontend/package-lock\.json'; Description = 'строит npm-кэш по frontend lock-файлу' },
    @{ Pattern = 'run:\s+npm ci'; Description = 'устанавливает frontend-зависимости воспроизводимо' },
    @{ Pattern = 'run:\s+npm run lint'; Description = 'запускает frontend-линтер' },
    @{ Pattern = 'run:\s+npm run test'; Description = 'запускает frontend-тесты' },
    @{ Pattern = 'run:\s+npm run build'; Description = 'собирает production frontend' },
    @{ Pattern = 'needs:\s+\[backend, frontend\]'; Description = 'запускает контейнерные проверки только после backend и frontend' },
    @{ Pattern = 'full-stack-container-smoke\.ps1'; Description = 'проверяет полный контейнерный стек' },
    @{ Pattern = 'persistence-container-smoke\.ps1'; Description = 'проверяет сохранность данных и изображений' },
    @{ Pattern = 'actions/checkout@[0-9a-f]{40}\s+#\s+v7'; Description = 'фиксирует checkout на полном SHA версии v7' },
    @{ Pattern = 'actions/setup-java@[0-9a-f]{40}\s+#\s+v6'; Description = 'фиксирует setup-java на полном SHA версии v6' },
    @{ Pattern = 'actions/setup-node@[0-9a-f]{40}\s+#\s+v7'; Description = 'фиксирует setup-node на полном SHA версии v7' }
)

foreach ($requirement in $requirements) {
    Assert-WorkflowContains `
        -Content $workflow `
        -Pattern $requirement.Pattern `
        -Description $requirement.Description
}

Write-Output 'CI workflow содержит все обязательные проверки backend, frontend и контейнеров.'
