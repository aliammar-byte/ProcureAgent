param([string]$BaseUrl = 'http://localhost:8080')

$ErrorActionPreference = 'Stop'
$suffix = [guid]::NewGuid().ToString('N')
$password = 'LocalTestOnly!2026'

$ready = $false
for ($attempt = 0; $attempt -lt 20; $attempt++) {
    try {
        $health = Invoke-RestMethod -Uri "$BaseUrl/actuator/health" -TimeoutSec 2
        if ($health.status -eq 'UP') { $ready = $true; break }
    } catch { }
    Start-Sleep -Seconds 1
}
if (-not $ready) { throw 'API did not become healthy within 20 seconds' }

function Invoke-JsonPost([string]$path, [object]$body, [string]$token = '') {
    $headers = @{}
    if ($token) { $headers.Authorization = "Bearer $token" }
    Invoke-RestMethod -Method Post -Uri "$BaseUrl$path" -Headers $headers -ContentType 'application/json' -Body ($body | ConvertTo-Json -Compress)
}

function Get-Status([string]$path, [string]$token) {
    try {
        Invoke-WebRequest -UseBasicParsing -Uri "$BaseUrl$path" -Headers @{ Authorization = "Bearer $token" } | Out-Null
        return 200
    } catch {
        return [int]$_.Exception.Response.StatusCode
    }
}

function Post-Status([string]$path, [object]$body, [hashtable]$headers) {
    try {
        Invoke-RestMethod -Method Post -Uri "$BaseUrl$path" -Headers $headers -ContentType 'application/json' -Body ($body | ConvertTo-Json -Depth 5 -Compress) | Out-Null
        return 200
    } catch {
        return [int]$_.Exception.Response.StatusCode
    }
}

$first = Invoke-JsonPost '/api/auth/register' @{ email = "first-$suffix@example.test"; password = $password; organizationName = 'First Test Org'; baseCurrency = 'USD'; timezone = 'UTC' }
$second = Invoke-JsonPost '/api/auth/register' @{ email = "second-$suffix@example.test"; password = $password; organizationName = 'Second Test Org'; baseCurrency = 'EUR'; timezone = 'Europe/Berlin' }

$own = Get-Status "/api/organizations/$($first.organizationId)" $first.token
$other = Get-Status "/api/organizations/$($second.organizationId)" $first.token
$login = Invoke-JsonPost '/api/auth/login' @{ email = "FIRST-$suffix@example.test"; password = $password }
$loginStatus = Get-Status "/api/organizations/$($first.organizationId)" $login.token
$badPassword = Post-Status '/api/auth/login' @{ email = "first-$suffix@example.test"; password = 'WrongPassword!2026' } @{}
$duplicateEmail = Post-Status '/api/auth/register' @{ email = "FIRST-$suffix@example.test"; password = $password; organizationName = 'Duplicate'; baseCurrency = 'USD'; timezone = 'UTC' } @{}
Invoke-RestMethod -Method Post -Uri "$BaseUrl/api/auth/logout" -Headers @{ Authorization = "Bearer $($login.token)" } | Out-Null
$revoked = Get-Status "/api/organizations/$($first.organizationId)" $login.token
$originalToken = Get-Status "/api/organizations/$($first.organizationId)" $first.token

$requisitionBody = @{
    justification = 'Replace failed office monitor'; department = 'Operations'; costCenter = 'OPS-1'
    category = 'Office equipment'; requiredDeliveryDate = '2027-01-15'; currency = 'USD'
    procurementMethod = 'DIRECT'; priority = 'NORMAL'
    lines = @(@{ description = 'Monitor'; specifications = '27 inch'; quantity = 1; unit = 'each'; estimatedUnitCost = 250 })
}
$requestKey = [guid]::NewGuid().ToString('N')
$requestHeaders = @{ Authorization = "Bearer $($first.token)"; 'Idempotency-Key' = $requestKey }
$requestUrl = "$BaseUrl/api/organizations/$($first.organizationId)/requisitions"
$created = Invoke-RestMethod -Method Post -Uri $requestUrl -Headers $requestHeaders -ContentType 'application/json' -Body ($requisitionBody | ConvertTo-Json -Depth 5 -Compress)
$duplicate = Invoke-RestMethod -Method Post -Uri $requestUrl -Headers $requestHeaders -ContentType 'application/json' -Body ($requisitionBody | ConvertTo-Json -Depth 5 -Compress)
$changedBody = $requisitionBody.Clone()
$changedBody.justification = 'Different need'
$conflictingKey = Post-Status "/api/organizations/$($first.organizationId)/requisitions" $changedBody $requestHeaders
$invalidBody = $requisitionBody.Clone()
$invalidBody.lines = @(@{ description = 'Invalid'; specifications = ''; quantity = 0; unit = 'each'; estimatedUnitCost = 10 })
$invalidLine = Post-Status "/api/organizations/$($first.organizationId)/requisitions" $invalidBody @{ Authorization = "Bearer $($first.token)"; 'Idempotency-Key' = [guid]::NewGuid().ToString('N') }
$unauthorizedCreate = Post-Status "/api/organizations/$($first.organizationId)/requisitions" $requisitionBody @{ Authorization = "Bearer $($second.token)"; 'Idempotency-Key' = [guid]::NewGuid().ToString('N') }
$requestCrossTenant = Get-Status "/api/organizations/$($first.organizationId)/requisitions/$($created.id)" $second.token
$submitted = Invoke-RestMethod -Method Post -Uri "$requestUrl/$($created.id)/submit" -Headers @{ Authorization = "Bearer $($first.token)" }
$submittedAgain = Invoke-RestMethod -Method Post -Uri "$requestUrl/$($created.id)/submit" -Headers @{ Authorization = "Bearer $($first.token)" }
$listed = Invoke-RestMethod -Uri $requestUrl -Headers @{ Authorization = "Bearer $($first.token)" }
$otherList = Invoke-RestMethod -Uri "$BaseUrl/api/organizations/$($second.organizationId)/requisitions" -Headers @{ Authorization = "Bearer $($second.token)" }

if ($own -ne 200 -or $other -ne 403 -or $loginStatus -ne 200 -or $revoked -ne 401 -or
    $badPassword -ne 401 -or $duplicateEmail -ne 409 -or $originalToken -ne 200 -or
    $duplicate.id -ne $created.id -or $conflictingKey -ne 409 -or $invalidLine -ne 400 -or
    $unauthorizedCreate -ne 403 -or $requestCrossTenant -ne 403 -or
    $created.id -notin @($listed | ForEach-Object { $_.id }) -or
    $created.id -in @($otherList | ForEach-Object { $_.id }) -or
    $submitted.status -ne 'SUBMITTED' -or $submittedAgain.version -ne $submitted.version) {
    throw "Workflow verification failed: own=$own crossTenant=$other login=$loginStatus revoked=$revoked originalToken=$originalToken badPassword=$badPassword duplicateEmail=$duplicateEmail conflictingKey=$conflictingKey invalidLine=$invalidLine unauthorizedCreate=$unauthorizedCreate requestCrossTenant=$requestCrossTenant"
}

Write-Output "Workflow verification passed: own=$own crossTenant=$other login=$loginStatus revoked=$revoked badPassword=$badPassword duplicateEmail=$duplicateEmail conflictingKey=$conflictingKey invalidLine=$invalidLine unauthorizedCreate=$unauthorizedCreate requestCrossTenant=$requestCrossTenant idempotent=$($duplicate.id -eq $created.id) submitted=$($submitted.status)"
