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

$owner = Post-Json '/api/auth/register' @{ email = "owner-$suffix@example.test"; password = $password; organizationName = 'Membership Test'; baseCurrency = 'USD'; timezone = 'UTC' }
$member = Post-Json '/api/auth/register' @{ email = "member-$suffix@example.test"; password = $password; organizationName = 'Member Home'; baseCurrency = 'USD'; timezone = 'UTC' }
$stranger = Post-Json '/api/auth/register' @{ email = "stranger-$suffix@example.test"; password = $password; organizationName = 'Stranger Home'; baseCurrency = 'USD'; timezone = 'UTC' }
$path = "/api/organizations/$($owner.organizationId)"
$before = Get-Status $path $member.token
$invite = Post-Json "$path/invitations" @{ email = "member-$suffix@example.test"; role = 'REQUESTER' } $owner.token
$wrongRecipient = Post-Status '/api/invitations/accept' @{ token = $invite.token } $stranger.token
$accepted = Post-Json '/api/invitations/accept' @{ token = $invite.token } $member.token
$after = Get-Status $path $member.token
$replay = Post-Status '/api/invitations/accept' @{ token = $invite.token } $member.token
$finalOwner = try {
    Invoke-WebRequest -UseBasicParsing -Method Delete -Uri "$BaseUrl$path/members/$($owner.userId)/roles/OWNER" -Headers @{ Authorization = "Bearer $($owner.token)" } | Out-Null
    204
} catch { [int]$_.Exception.Response.StatusCode }
Invoke-RestMethod -Method Delete -Uri "$BaseUrl$path/members/$($member.userId)/roles/REQUESTER" -Headers @{ Authorization = "Bearer $($owner.token)" } | Out-Null
$removed = Get-Status $path $member.token

if ($before -ne 403 -or $wrongRecipient -ne 403 -or $accepted.role -ne 'REQUESTER' -or
    $after -ne 200 -or $replay -ne 409 -or $finalOwner -ne 409 -or $removed -ne 403) {
    throw "Membership verification failed: before=$before wrongRecipient=$wrongRecipient after=$after replay=$replay finalOwner=$finalOwner removed=$removed"
}
Write-Output "Membership verification passed: before=$before wrongRecipient=$wrongRecipient after=$after replay=$replay finalOwner=$finalOwner removed=$removed"
