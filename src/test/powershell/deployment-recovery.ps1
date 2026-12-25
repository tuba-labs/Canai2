# Dot-sourced in the disposable launcher so later probes use the final owner.
# Migrate the same installation after exercising the legacy hook queue.
& powershell.exe -NoProfile -NonInteractive -ExecutionPolicy Bypass -File $launcher -Action install -BoardId fixture @options
if ($LASTEXITCODE) { throw 'Could not bind deployment board.' }
Start-Probes 2
Invoke-Launcher deploy
Complete-Probes
$current = Get-Record $receipt
Assert-ReleaseJars @($original.jar, $current.jar)
& "$PSScriptRoot/deployment-retention.ps1"
$current = Get-Record $receipt
Assert-Serving $current
Assert-Mcp

Invoke-Launcher queue $true
$before = @(Get-ChildItem (Join-Path $state 'releases')).Count
foreach ($attempt in 1,2) {
    & powershell.exe -NoProfile -NonInteractive -ExecutionPolicy Bypass -File $launcher -Action check -Owner $current.instance
    if ($LASTEXITCODE) { throw 'Unchanged check failed.' }
    Assert-Serving $current
    if (@(Get-ChildItem (Join-Path $state 'releases')).Count -ne $before) { throw 'Rebuilt unchanged release.' }
}
Invoke-Git $publisher commit --allow-empty -m 'Manual deployment'
[IO.File]::WriteAllText((Join-Path $Directory 'fail-build'), 'fail')
Start-Probes controls
Complete-Probes
$current = Get-Record $receipt
Assert-Serving $current
Assert-Mcp
if ($current.commit -cne (Invoke-Git $publisher rev-parse HEAD)) { throw 'Manual deployment missed the latest commit.' }
$before = @(Get-ChildItem (Join-Path $state 'releases')).Count
Invoke-Git $publisher commit --allow-empty -m 'First scheduled ticket'
Invoke-Git $publisher commit --allow-empty -m 'Second scheduled ticket'
$latest = Invoke-Git $publisher rev-parse HEAD
[IO.File]::WriteAllText((Join-Path $Directory 'deployment-tick'), $latest)
Wait-For 'automatic deployment' { (Get-Record $receipt).commit -ceq $latest }
$current = Get-Record $receipt
Assert-Serving $current
Assert-Mcp
if (@(Get-ChildItem (Join-Path $state 'releases')).Count -ne $before + 1) { throw 'Expected one scheduled build.' }
$saved = (Invoke-WebRequest "$url/settings" -UseBasicParsing -TimeoutSec 30).Content
if ($saved -notmatch '<input[^>]*name="automaticDeployment"[^>]*checked' -or
    $saved -notmatch '<input[^>]*name="deploymentMinutes"[^>]*value="1"') {
    throw 'The replacement lost the deployment schedule.'
}
if ($current.agent -ne $agent -or !(Get-Process -Id $child -ErrorAction SilentlyContinue)) {
    throw 'Manual or scheduled replacement interrupted the harness.'
}

$failedJars = @($original.jar, $current.jar)
foreach ($fault in 'fail-build','fail-ready','fail-activation') {
    $existing = (Get-ChildItem -LiteralPath $releases -Directory).Name
    $marker = Join-Path $Directory $fault
    [IO.File]::WriteAllText($marker, 'fail')
    Invoke-Launcher deploy $true
    [IO.File]::Delete($marker)
    Assert-Serving $current
    if (Test-Path -LiteralPath $pending) { throw "Leaked candidate after $fault." }
    if ($fault -ne 'fail-build') {
        $candidate = Get-ChildItem -LiteralPath $releases -Directory |
            Where-Object { $_.Name -notin $existing }
        $failedJars += Join-Path $candidate.FullName 'Canai-1.0-SNAPSHOT.jar'
    }
    Assert-ReleaseJars $failedJars
}
# Lose a successful reload acknowledgement. Restore the live configuration and previous owner.
$config = Join-Path $state 'canai-proxy.ps1'
$originalScript = [IO.File]::ReadAllText($config)
$fault = @"
`$script:lost = `$false
function Set-Route(`$proxy, `$config) {
    `$null = Invoke-Local `$proxy.admin '/load' `$config
    if (!`$script:lost) {
        `$script:lost = `$true
        throw 'Lost reload response.'
    }
}
"@
[IO.File]::AppendAllText($config, "`r`n$fault`r`n")
Invoke-Launcher deploy $true
Assert-Serving $current
Assert-Mcp
if (Test-Path -LiteralPath $pending) { throw 'Leaked candidate after lost acknowledgement.' }
[IO.File]::WriteAllText($config, $originalScript)
# Reject a real /load in the isolated installed launcher.
$config = Join-Path $state 'canai-proxy.ps1'
[IO.File]::AppendAllText($config, "`r`nfunction New-Configuration { '{`"invalid`":true}' }`r`n")
Invoke-Launcher deploy $true
Assert-Serving $current
Assert-Mcp
if (Test-Path -LiteralPath $pending) { throw 'Leaked candidate after rejected reload.' }
if ($current.agent -ne $agent -or !(Get-Process -Id $child -ErrorAction SilentlyContinue)) {
    throw 'Rollback interrupted the harness.'
}
[IO.File]::WriteAllText($config, $originalScript)
