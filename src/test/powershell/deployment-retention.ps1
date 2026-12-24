# Run inside deployment-drain's disposable installation, with the original agent still busy.
$retiring = Join-Path $state 'retiring.json'
$service = Join-Path $state 'agent.json'
$upgrade = Join-Path $state 'upgrade.json'

function Invoke-Check($owner) {
    $output = & powershell.exe -NoProfile -NonInteractive -ExecutionPolicy Bypass -File $launcher -Action check -Owner $owner
    if ($LASTEXITCODE) { throw "Recovery failed: $output" }
    $output -join ''
}

# Simulate interruption immediately after publishing the new owner, before retiring the old.
$processScript = Join-Path $state 'canai-process.ps1'
$saved = [IO.File]::ReadAllText($processScript)
try {
    [IO.File]::AppendAllText($processScript, @'

$writeReceipt = ${function:Write-Receipt}
function Write-Receipt($path, $info) {
    & $writeReceipt $path $info
    if ($path -eq $receipt) { throw 'Interrupted publication.' }
}
'@)
    Invoke-Launcher deploy $true
} finally { [IO.File]::WriteAllText($processScript, $saved) }
$replacement = Get-Record $receipt
Assert-Serving $replacement
if ((Get-Record $pending).jar -ne $replacement.jar -or (Get-Record $retiring).jar -ne $current.jar -or
    !(Get-Process -Id $current.id -ErrorAction SilentlyContinue)) { throw 'Expected an unfinished handover.' }
Assert-ReleaseJars @($original.jar, $current.jar, $replacement.jar)
& powershell.exe -NoProfile -NonInteractive -ExecutionPolicy Bypass -File $launcher -Action check -Owner $current.instance
if ($LASTEXITCODE -ne 1) { throw 'Expected stale owner rejection.' }
Assert-ReleaseJars @($original.jar, $current.jar, $replacement.jar)

$stale = [IO.Directory]::CreateDirectory((Join-Path $releases "$($current.commit)-$([guid]::NewGuid().ToString('N'))"))
$name = 'Canai-1.0-SNAPSHOT.jar'
$locked = Join-Path $stale.FullName $name
[IO.File]::WriteAllText($locked, 'obsolete')
$stream = [IO.File]::Open($locked, 'Open', 'Read', 'None')
try {
    $message = Invoke-Check $replacement.instance
    if (!$message.Contains('Cannot clean release') -or !$message.Contains($stale.Name)) {
        throw "Missing locked JAR diagnostic: $message"
    }
    if ((Test-Path -LiteralPath $pending) -or (Test-Path -LiteralPath $retiring) -or
        (Get-Process -Id $current.id -ErrorAction SilentlyContinue)) { throw 'Retirement did not finish.' }
    Assert-ReleaseJars @($original.jar, $replacement.jar, $locked)
} finally { $stream.Dispose() }

# A partial upgrade or an untrustworthy service path must prevent even an unchanged check
# from deleting anything. Restore the fixture's actual receipts before the next check.
foreach ($file in $upgrade, $service) {
    $bytes = [IO.File]::ReadAllBytes($file)
    try {
        $record = Get-Record $file
        if ($file -eq $upgrade) { $record.phase = 'building' }
        else { $record.jar = $env:CANAI_FIXTURE_JAR }
        [IO.File]::WriteAllText($file, ($record | ConvertTo-Json))
        $message = Invoke-Check $replacement.instance
        if (!$message.Contains('Release cleanup deferred')) { throw "Expected deferred cleanup: $message" }
        Assert-ReleaseJars @($original.jar, $replacement.jar, $locked)
    } finally { [IO.File]::WriteAllBytes($file, $bytes) }
}

$outside = [IO.Directory]::CreateDirectory((Join-Path $Directory 'outside'))
$link = Join-Path $releases "$($current.commit)-$([guid]::NewGuid().ToString('N'))"
$null = New-Item -ItemType Junction -Path $link -Target $outside.FullName
try {
    $keep = @(
        (Join-Path $outside.FullName $name)
        (Join-Path $releases $name)
        (Join-Path $stale.FullName 'other.jar')
        (Join-Path $stale.FullName 'Canai-9.9.jar')
        (Join-Path $stale.FullName 'Canai-1.0-SNAPSHOT-sources.jar')
        (Join-Path $stale.FullName 'receipt.json')
        (Join-Path $stale.FullName 'app.log')
        (Join-Path $stale.FullName 'agent.log')
    )
    foreach ($path in $keep) { [IO.File]::WriteAllText($path, 'keep') }
    $null = Invoke-Check $replacement.instance
    if (Test-Path -LiteralPath $locked) { throw 'Retry did not remove the unlocked JAR.' }
    foreach ($path in $keep) {
        if ([IO.File]::ReadAllText($path) -cne 'keep') { throw "Changed unrelated file: $path" }
    }
} finally { [IO.Directory]::Delete($link) }
Assert-ReleaseJars @($original.jar, $replacement.jar)
