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

function Post-Json([string]$path, [object]$body, [string]$token = '') {
    $headers = @{}
    if ($token) { $headers.Authorization = "Bearer $token" }
    Invoke-RestMethod -Method Post -Uri "$BaseUrl$path" -Headers $headers -ContentType 'application/json' -Body ($body | ConvertTo-Json -Compress)
}

function Get-Status([string]$path, [string]$token) {
    try { Invoke-WebRequest -UseBasicParsing -Uri "$BaseUrl$path" -Headers @{ Authorization = "Bearer $token" } | Out-Null; return 200 }
    catch { return [int]$_.Exception.Response.StatusCode }
}

function Post-Status([string]$path, [object]$body, [string]$token) {
    try { Post-Json $path $body $token | Out-Null; return 200 }
    catch { return [int]$_.Exception.Response.StatusCode }
}

$first = Post-Json '/api/auth/register' @{ email = "supplier-first-$suffix@example.test"; password = $password; organizationName = 'Supplier Test One'; baseCurrency = 'USD'; timezone = 'UTC' }
$second = Post-Json '/api/auth/register' @{ email = "supplier-second-$suffix@example.test"; password = $password; organizationName = 'Supplier Test Two'; baseCurrency = 'USD'; timezone = 'UTC' }
$path = "/api/organizations/$($first.organizationId)/suppliers"
$supplier = Post-Json $path @{ legalName = "Test Supplier $suffix"; tradingName = 'Test Trading'; contactEmail = 'supplier@example.test'; category = 'Office equipment'; countryCode = 'US' } $first.token
$crossTenant = Get-Status "$path/$($supplier.id)" $second.token
$supplierInvite = Post-Json "/api/organizations/$($first.organizationId)/invitations" @{ email = "supplier-second-$suffix@example.test"; role = 'SUPPLIER'; supplierId = $supplier.id } $first.token
$supplierJoin = Post-Json '/api/invitations/accept' @{ token = $supplierInvite.token } $second.token
$supplierInternalAccess = Get-Status $path $second.token
$earlyActivation = Post-Status "$path/$($supplier.id)/activate" @{ reason = 'Reviewed' } $first.token

$pdf = "%PDF-1.4`n"
$offsets = New-Object 'System.Collections.Generic.List[int]'
$objects = @(
    '<< /Type /Catalog /Pages 2 0 R >>',
    '<< /Type /Pages /Kids [3 0 R] /Count 1 >>',
    '<< /Type /Page /Parent 2 0 R /MediaBox [0 0 612 792] >>'
)
for ($index = 0; $index -lt $objects.Count; $index++) {
    $offsets.Add([Text.Encoding]::ASCII.GetByteCount($pdf))
    $pdf += "$($index + 1) 0 obj`n$($objects[$index])`nendobj`n"
}
$xref = [Text.Encoding]::ASCII.GetByteCount($pdf)
$pdf += "xref`n0 4`n0000000000 65535 f `n"
foreach ($offset in $offsets) { $pdf += ('{0:D10} 00000 n ' -f $offset) + "`n" }
$pdf += "trailer`n<< /Size 4 /Root 1 0 R >>`nstartxref`n$xref`n%%EOF`n"
$pdfPath = Join-Path $env:TEMP "procureagent-$suffix.pdf"
[IO.File]::WriteAllBytes($pdfPath, [Text.Encoding]::ASCII.GetBytes($pdf))
$expectedHash = (Get-FileHash -Algorithm SHA256 -LiteralPath $pdfPath).Hash
try {
    $response = curl.exe -s -H "Authorization: Bearer $($first.token)" -F "file=@$pdfPath;type=application/pdf" -F 'expiresOn=2027-12-31' "$BaseUrl$path/$($supplier.id)/documents"
    $document = $response | ConvertFrom-Json
    if (-not $document.id) { throw "PDF upload failed: $response" }
} finally {
    Remove-Item -LiteralPath $pdfPath -ErrorAction SilentlyContinue
}

$downloadPath = Join-Path $env:TEMP "procureagent-download-$suffix.pdf"
try {
    $downloadStatus = curl.exe -s -o $downloadPath -w '%{http_code}' -H "Authorization: Bearer $($first.token)" "$BaseUrl$path/$($supplier.id)/documents/$($document.id)/download"
    $downloadHash = (Get-FileHash -Algorithm SHA256 -LiteralPath $downloadPath).Hash
} finally {
    Remove-Item -LiteralPath $downloadPath -ErrorAction SilentlyContinue
}
$crossTenantDownload = curl.exe -s -o NUL -w '%{http_code}' -H "Authorization: Bearer $($second.token)" "$BaseUrl$path/$($supplier.id)/documents/$($document.id)/download"
$documents = Invoke-RestMethod -Uri "$BaseUrl$path/$($supplier.id)/documents" -Headers @{ Authorization = "Bearer $($first.token)" }

$reviewed = Post-Json "$path/$($supplier.id)/documents/$($document.id)/review" @{} $first.token
$active = Post-Json "$path/$($supplier.id)/activate" @{ reason = 'Registration document reviewed' } $first.token
$suspended = Post-Json "$path/$($supplier.id)/suspend" @{ reason = 'Temporary hold' } $first.token
$listed = Invoke-RestMethod -Uri "$BaseUrl$path" -Headers @{ Authorization = "Bearer $($first.token)" }
$otherList = Invoke-RestMethod -Uri "$BaseUrl/api/organizations/$($second.organizationId)/suppliers" -Headers @{ Authorization = "Bearer $($second.token)" }

if ($supplier.status -ne 'PENDING_REVIEW' -or $crossTenant -ne 403 -or $earlyActivation -ne 409 -or
    $supplierJoin.role -ne 'SUPPLIER' -or $supplierInternalAccess -ne 403 -or
    $downloadStatus -ne '200' -or $downloadHash -ne $expectedHash -or $crossTenantDownload -ne '403' -or
    $document.id -notin @($documents | ForEach-Object { $_.id }) -or
    -not $reviewed.reviewed -or $active.status -ne 'ACTIVE' -or $suspended.status -ne 'SUSPENDED' -or
    $supplier.id -notin @($listed | ForEach-Object { $_.id }) -or $supplier.id -in @($otherList | ForEach-Object { $_.id })) {
    throw "Supplier verification failed: crossTenant=$crossTenant supplierInternalAccess=$supplierInternalAccess earlyActivation=$earlyActivation download=$downloadStatus crossTenantDownload=$crossTenantDownload active=$($active.status) suspended=$($suspended.status)"
}
Write-Output "Supplier verification passed: crossTenant=$crossTenant supplierInternalAccess=$supplierInternalAccess earlyActivation=$earlyActivation download=$downloadStatus crossTenantDownload=$crossTenantDownload reviewed=$($reviewed.reviewed) active=$($active.status) suspended=$($suspended.status)"
