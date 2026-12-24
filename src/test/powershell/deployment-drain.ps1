param([string]$Directory)
$ErrorActionPreference = 'Stop'
$publisher = Join-Path $Directory 'publisher'
$checkout = Join-Path $Directory 'test checkout'
$state = Join-Path $Directory 'launcher state'
$releases = Join-Path $state 'releases'
$receipt = Join-Path $state 'running.json'
$pending = Join-Path $state 'pending.json'
$proxy = Join-Path $state 'proxy.json'
$warming = Join-Path $Directory 'warming'
$env:CANAI_FIXTURE_JAR = Join-Path $Directory 'fixture.jar'
# The adapter invokes "exec" as the first argument in the disposable workspace.
$env:CANAI_CODEX_EXECUTABLE = (Get-Command node.exe -CommandType Application | Select-Object -First 1).Source
Copy-Item -LiteralPath 'src/test/powershell/deployment-harness.cjs' -Destination (Join-Path $Directory 'exec')
$probe = [Net.Sockets.TcpListener]::new([Net.IPAddress]::Loopback, 0)
$probe.Start()
try { $port = $probe.LocalEndpoint.Port } finally { $probe.Stop() }
$url = "http://127.0.0.1:$port"
$launcher = (Resolve-Path 'scripts/restart-test.ps1').ProviderPath
$options = @('-Source', $checkout, '-StateDirectory', $state, '-Port', $port)
$browser = @("$env:ProgramFiles\Google\Chrome\Application\chrome.exe",
    ([Environment]::GetFolderPath('ProgramFilesX86') + '\Microsoft\Edge\Application\msedge.exe')) |
    Where-Object { Test-Path -LiteralPath $_ } | Select-Object -First 1
if (!$browser) { throw 'Install Chrome or Edge for the browser recovery probe.' }

function Invoke-Git($where) {
    $output = & git.exe -c core.hooksPath=NUL -C $where @args
    if ($LASTEXITCODE) { throw "Fixture Git failed: $args" }
    $output
}

function Invoke-Launcher($action, $expectFailure=$false) {
    & powershell.exe -NoProfile -NonInteractive -ExecutionPolicy Bypass -File $launcher -Action $action @options
    if (($LASTEXITCODE -ne 0) -ne $expectFailure) { throw "Unexpected launcher result: $action $LASTEXITCODE" }
}

function Wait-For($description, [scriptblock]$condition) {
    $deadline = [DateTime]::UtcNow.AddSeconds(125)
    while (!(& $condition)) {
        if ([DateTime]::UtcNow -ge $deadline) { throw "Timed out waiting for $description." }
        Start-Sleep -Milliseconds 150
    }
}

function Get-Record($file) {
    if (Test-Path -LiteralPath $file) { Get-Content -Raw -LiteralPath $file -Encoding UTF8 | ConvertFrom-Json }
}

function Assert-ReleaseJars([string[]]$expected) {
    $actual = @(Get-ChildItem -LiteralPath $releases -Directory | ForEach-Object {
        Get-ChildItem -LiteralPath $_.FullName -File -Filter 'Canai-1.0-SNAPSHOT.jar'
    })
    if ($actual.Count -ne $expected.Count -or ($actual.FullName | Where-Object { $_ -notin $expected })) {
        throw "Expected only $expected, found $($actual.FullName)."
    }
}

function Assert-Serving($expected) {
    $notice = Invoke-RestMethod "$url/restart/status" -TimeoutSec 5
    if ($notice.status.instance -ne $expected.instance -or $notice.status.phase -ne 'NORMAL' -or
        (Get-Record $receipt).id -ne $expected.id -or (Get-Record $proxy).id -ne $proxyId) {
        throw 'Wrong owner or proxy.'
    }
    $preview = Invoke-WebRequest "$url/markdown/preview" -UseBasicParsing -Method Post -ContentType text/plain -Body 'probe' -TimeoutSec 5
    if ($preview.StatusCode -ne 200) { throw 'Writes did not reopen.' }
}

function Assert-Mcp {
    $headers = @{Authorization="Bearer $credential"; Accept='application/json, text/event-stream'}
    $body = '{"jsonrpc":"2.0","id":1,"method":"tools/list","params":{}}'
    $call = @{Uri="$url/mcp/boards/fixture"; UseBasicParsing=$true; Headers=$headers
        Method='POST'; ContentType='application/json'; Body=$body; TimeoutSec=10}
    $result = Invoke-WebRequest @call
    if (!$result.Content.Contains('get_ticket')) { throw 'Missing authenticated board tools.' }
    foreach ($header in 'X-Forwarded-For','Forwarded','X-Forwarded-Port','Origin','Authorization') {
        $headers[$header] = 'invalid'
        try {
            $null = Invoke-WebRequest @call
            throw "Accepted invalid $header"
        } catch [Net.WebException] {
            if ([int]$_.Exception.Response.StatusCode -ne 401) { throw }
        }
        $headers.Remove($header)
    }
}

function Start-Probes($round) {
    $folder = [IO.Directory]::CreateDirectory((Join-Path $Directory "round-$round")).FullName
    $script:probeFolder = $folder
    $script:monitor = Start-Process -FilePath 'node.exe' -ArgumentList @('src/test/powershell/deployment-probes.mjs',
        ('"' + $folder + '"'), $port, ('"' + $browser + '"')) -WindowStyle Hidden `
        -RedirectStandardOutput "$folder\probe.log" -RedirectStandardError "$folder\probe.err" -PassThru
    Wait-For 'browser' {
        if (Test-Path -LiteralPath "$folder\probes-ready") { return $true }
        if ($monitor.HasExited) { throw "Probe failed: $(Get-Content "$folder\probe.err")" }
        return $false
    }
}

function Complete-Probes {
    if (!$monitor.WaitForExit(30000) -or $monitor.ExitCode) {
        throw "Probe failed: $(Get-Content "$probeFolder\probe.err")"
    }
    Get-Content "$probeFolder\probe.log"
}

Invoke-Git $Directory init -b test $publisher
Invoke-Git $publisher config user.email test@example.invalid
Invoke-Git $publisher config user.name Fixture
[IO.File]::WriteAllLines((Join-Path $publisher 'mvnw.cmd'), @(
    '@echo off', 'if exist ..\fail-build exit /b 3', 'ping 127.0.0.1 -n 3 >nul',
    'if not exist target mkdir target', 'copy /y "%CANAI_FIXTURE_JAR%" target\Canai-1.0-SNAPSHOT.jar >nul'))
[IO.File]::WriteAllText((Join-Path $publisher 'pom.xml'), '<project><artifactId>Canai</artifactId><version>1.0-SNAPSHOT</version></project>')
Invoke-Git $publisher add .
Invoke-Git $publisher commit -m 'Initial test version'
Invoke-Git $Directory clone $publisher $checkout
$null = [IO.Directory]::CreateDirectory($state)
Get-ChildItem 'target/caddy_*_windows_*.zip' | Copy-Item -Destination $state
Invoke-Launcher install
$launcher = Join-Path $state 'restart-test.ps1'
try {
    $legacy = Join-Path $Directory 'legacy'
    [IO.File]::WriteAllText($legacy, 'old interface')
    Invoke-Launcher deploy
    [IO.File]::Delete($legacy)
    $original = Get-Record $receipt
    $proxyId = (Get-Record $proxy).id
    Assert-Serving $original
    $board = [IO.Directory]::CreateDirectory((Join-Path $env:CANAI_RUNTIME_DIR 'boards/fixture'))
    $registration = Join-Path $board.FullName 'checkout'
    Invoke-Git $registration init -b test
    $origin = Invoke-Git $checkout config --get remote.origin.url
    [IO.File]::WriteAllLines((Join-Path $board.FullName 'settings.yml'), @('id: fixture','name: Fixture',"gitPath: $origin"))
    [IO.File]::WriteAllLines((Join-Path $registration '.canai/board-settings.yml'), @('testingBranch: test', 'deploymentBranch: main'))
    # Old hook launchers stored neither a board binding nor branch and origin in running.json.
    $legacyReceipt = $original | Select-Object -Property * -ExcludeProperty branch,origin
    [IO.File]::WriteAllText($receipt, ($legacyReceipt | ConvertTo-Json))
    $before = @(Get-ChildItem (Join-Path $state 'releases')).Count
    Invoke-Launcher queue
    Wait-For 'unchanged hook compatibility check' {
        Get-ChildItem -LiteralPath $state -Filter 'deploy-*.log' | Select-String 'Agent outdated'
    }
    if (@(Get-ChildItem (Join-Path $state 'releases')).Count -ne $before) { throw 'Rebuilt for hook.' }
    $outdated = $original
    $failedBuild = Join-Path $Directory 'fail-build'
    [IO.File]::WriteAllText($failedBuild, 'fail')
    $session = Invoke-WebRequest "$url/restart/session" -SessionVariable web -UseBasicParsing
    $form = @{owner=$original.instance; settingsToken=$session.Headers['X-Canai-Token']}
    $attempt = Invoke-RestMethod "$url/settings/agent" -WebSession $web -Method Post -Body $form
    if (!$attempt.pending) { throw "Could not submit upgrade: $($attempt.message)" }
    Wait-For 'upgrade failure with restored admission' {
        $view = Invoke-RestMethod "$url/settings/agent"
        $view.available -and $view.message.Contains('Upgrade failed') -and
            (Invoke-RestMethod "$url/restart/status").status.acceptingWork
    }
    Assert-Serving $original
    Assert-ReleaseJars @($original.jar)
    [IO.File]::Delete($failedBuild)
    Start-Probes upgrade
    Complete-Probes
    $original = Get-Record $receipt
    $proxyId = (Get-Record $proxy).id
    Assert-Serving $original
    if ($original.commit -cne $outdated.commit -or $original.agent -eq $outdated.agent -or
        $original.id -eq $outdated.id -or (Test-Path (Join-Path $state 'managed.json'))) {
        throw 'Same-revision hook upgrade failed.'
    }
    Wait-For 'obsolete hook release cleanup' { !(Test-Path -LiteralPath $outdated.jar) }
    Assert-ReleaseJars @($original.jar)
    $credential = & "$env:JAVA_HOME\bin\java.exe" --add-modules jdk.attach -jar $env:CANAI_FIXTURE_JAR issue $original.id
    if ($LASTEXITCODE) { throw 'JMX issue failed.' }
    Assert-Mcp
    $settings = Invoke-WebRequest "$url/settings" -UseBasicParsing -TimeoutSec 30
    if (!$settings.Content.Contains('id="restart-notice"')) { throw 'Missing reconnection script.' }
    $logs = Split-Path -Parent $original.jar
    if (!([Net.WebUtility]::HtmlDecode($settings.Content)).Contains($logs) -or
        !(Test-Path -LiteralPath (Join-Path $logs 'app.log')) -or
        !(Test-Path -LiteralPath (Join-Path $logs 'app-errors.log'))) {
        throw 'Missing launcher logs.'
    }

    [IO.File]::WriteAllText((Join-Path $Directory 'trigger'), 'run')
    Wait-For 'blocked harness' {
        $run = Join-Path $Directory 'run-id'
        if (Test-Path -LiteralPath $run) {
            $id = [IO.File]::ReadAllText($run)
            $result = Get-Record (Join-Path $env:CANAI_RUNTIME_DIR "agent/runs/$id/result.json")
            if ($result) {
                Get-Content -LiteralPath (Join-Path $Directory 'offline-run/stderr.log') -Tail 10 | Out-Host
                throw "Offline harness stopped early ($($result.state))."
            }
        }
        Test-Path -LiteralPath (Join-Path $Directory 'blocked')
    }
    $child = [int][IO.File]::ReadAllText((Join-Path $Directory 'blocked'))
    $agent = (Get-Record (Join-Path $state 'agent.json')).id
    Start-Probes 1
    # Hold a write on Jetty itself so a proxy-generated 100 cannot hide an unadmitted write.
    $client = [Net.Sockets.TcpClient]::new('127.0.0.1', $original.port)
    $client.ReceiveTimeout = 20000
    $stream = $client.GetStream()
    $reader = [IO.StreamReader]::new($stream, [Text.Encoding]::ASCII)
    $headers = @('POST /markdown/preview HTTP/1.1', "Host: 127.0.0.1:$($original.port)", 'Content-Type: text/plain',
        'Content-Length: 4', 'Expect: 100-continue', 'Connection: close', '', '') -join [Environment]::NewLine
    $bytes = [Text.Encoding]::ASCII.GetBytes($headers)
    $stream.Write($bytes, 0, $bytes.Length)
    if ($reader.ReadLine() -notmatch ' 100 ') { throw 'Jetty did not accept the held write.' }
    while ($reader.ReadLine()) { }

    Invoke-Git $publisher commit --allow-empty -m 'Begin ordinary handover'
    [IO.File]::WriteAllText($warming, 'wait')
    Invoke-Launcher queue
    Wait-For 'listening candidate' {
        $candidate = Get-Record $pending
        if (!$candidate) { return $false }
        try { return (Invoke-RestMethod "http://127.0.0.1:$($candidate.port)/restart/status").status.phase -eq 'RESTARTING' }
        catch { return $false }
    }
    $stream.WriteByte(100)
    Assert-Serving $original
    Assert-ReleaseJars @($original.jar, (Get-Record $pending).jar)
    [IO.File]::Delete($warming)
    Wait-For 'agent detached while the admitted write is draining' {
        $status = (Invoke-RestMethod "$url/restart/status" -TimeoutSec 5).status
        if ($status.instance -ne $original.instance) { throw 'Owner changed before the write finished.' }
        !$status.acceptingWork -and $status.workers -eq 0 -and $status.phase -eq 'NORMAL'
    }
    Assert-Serving $original
    Invoke-Git $publisher commit --allow-empty -m 'Ticket finished during drain'
    $latest = Invoke-Git $publisher rev-parse HEAD
    Invoke-Launcher queue
    $bytes = [Text.Encoding]::ASCII.GetBytes('one')
    # Keep the request open beyond both hook and shutdown timeouts.
    foreach ($byte in $bytes) {
        Start-Sleep -Seconds 11
        Assert-Serving $original
        $stream.WriteByte($byte)
    }
    if ($reader.ReadLine() -notmatch ' 200 ') { throw 'Admitted write was rejected.' }
    # A complete HTTP response can precede socket shutdown during handover.
    $length = $null
    while ($header = $reader.ReadLine()) {
        if ($header -match '^Content-Length:\s*(\d+)$') { $length = [int]$Matches[1] }
    }
    if ($null -ne $length) {
        $body = [char[]]::new($length)
        if ($reader.ReadBlock($body, 0, $length) -ne $length) { throw 'Incomplete preview.' }
        $preview = -join $body
    } else {
        $preview = $reader.ReadToEnd()
    }
    if (!$preview.Contains('done')) { throw 'Admitted write was interrupted.' }
    $client.Dispose()

    Wait-For 'both hook requests to share the restart' {
        Get-ChildItem -LiteralPath $state -Filter 'deploy-*.log' | Select-String 'overlapping deployment already started'
    }
    Get-ChildItem -LiteralPath $state -Filter 'deploy-*.log' |
        Select-String 'Write pause' | ForEach-Object { $_.Line }
    Complete-Probes
    $current = Get-Record $receipt
    if ($current.commit -cne $latest -or $current.id -eq $original.id) { throw 'Wrong deployed commit.' }
    Assert-ReleaseJars @($original.jar, $current.jar)
    Assert-Serving $current
    Assert-Mcp
    if ($current.agent -ne $agent -or !(Get-Process -Id $child -ErrorAction SilentlyContinue)) {
        throw 'Deployment replaced the service or interrupted the harness.'
    }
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
    [IO.File]::WriteAllText((Join-Path $Directory 'finish'), 'finish')
    Wait-For 'original harness response' {
        if (Test-Path -LiteralPath (Join-Path $Directory 'collected')) { return $true }
        if (Select-String -LiteralPath (Join-Path (Split-Path $current.jar) 'app-errors.log') -Pattern 'DeploymentAgentProbe') {
            throw 'The replacement could not collect the harness response.'
        }
        return $false
    }
    if ([IO.File]::ReadAllText((Join-Path $Directory 'collected')) -ne "$($current.id) $child") {
        throw 'Wrong owner or harness result.'
    }
    [IO.File]::WriteAllText($config, $originalScript)
    Invoke-Launcher stop
    $hold = Join-Path $Directory 'hold-work'
    [IO.File]::WriteAllText($hold, 'hold')
    [IO.File]::WriteAllText($legacy, 'old interface')
    Invoke-Launcher deploy
    [IO.File]::Delete($legacy)
    $current = Get-Record $receipt
    Assert-ReleaseJars @($current.jar)
    $agent = $current.agent
    $proxyId = (Get-Record $proxy).id
    $before = @(Get-ChildItem (Join-Path $state 'releases')).Count
    $session = Invoke-WebRequest "$url/restart/session" -SessionVariable web -UseBasicParsing
    $token = $session.Headers['X-Canai-Token']
    $check = Invoke-RestMethod "$url/r/fixture/deploy" -WebSession $web -Method Post -Body @{ticketToken=$token}
    if (!$check.message.Contains('requested')) { throw "Deploy now was not admitted: $($check.message)" }
    Wait-For 'Deploy now without agent replacement' {
        (Invoke-RestMethod "$url/settings/agent").available
    }
    Assert-Serving $current
    if ((Invoke-RestMethod "$url/settings/agent").label -ne 'Agent outdated' -or
        @(Get-ChildItem (Join-Path $state 'releases')).Count -ne $before) {
        throw 'Unchanged managed deployment did not preserve the outdated agent.'
    }
    $form = @{owner=$current.instance; settingsToken=$token}
    foreach ($attempt in 1,2) {
        $upgrade = Invoke-RestMethod "$url/settings/agent" -WebSession $web -Method Post -Body $form
        if (!$upgrade.pending) { throw "Managed upgrade rejected: $($upgrade.message)" }
    }
    $result = Join-Path $state 'upgrade.json'
    Wait-For 'full upgrade drain' { (Get-Record $result).phase -eq 'draining' }
    $status = (Invoke-RestMethod "$url/restart/status").status
    if ($status.acceptingWork -or $status.handover -or $status.workers -ne 1 -or
        $status.operations.INVESTIGATION -ne 1) { throw 'Upgrade failed to retain admitted work.' }
    & powershell.exe -NoProfile -NonInteractive -ExecutionPolicy Bypass -File $launcher -Action check -Owner $current.instance
    if ($LASTEXITCODE -ne 2) { throw 'Competing check was not skipped.' }
    Assert-ReleaseJars @($current.jar)
    Invoke-Git $publisher commit --allow-empty -m 'Published during upgrade drain'
    $latest = Invoke-Git $publisher rev-parse HEAD
    [IO.File]::Delete($hold)
    Wait-For 'verified managed upgrade' {
        $phase = (Get-Record $result).phase
        if ($phase -eq 'failed') { throw 'Managed upgrade failed.' }
        $phase -eq 'verified'
    }
    Wait-For 'obsolete managed release cleanup' { !(Test-Path -LiteralPath $current.jar) }
    $current = Get-Record $receipt
    Assert-ReleaseJars @($current.jar)
    $proxyId = (Get-Record $proxy).id
    Assert-Serving $current
    if ($current.commit -cne $latest -or $current.agent -eq $agent -or
        $current.jar -ne (Get-Record (Join-Path $state 'agent.json')).jar -or
        !(Test-Path (Join-Path $Directory 'completed-work')) -or
        !(Invoke-RestMethod "$url/restart/status").status.acceptingWork) {
        throw 'Managed upgrade missed work, release, service or admission.'
    }
    $agent = $current.agent
    Invoke-Launcher stop
    foreach ($file in $receipt, $proxy, $pending, (Join-Path $state 'agent.json')) {
        if (Test-Path -LiteralPath $file) { throw "Stale receipt $file." }
    }
    if ((Get-Process -Id $proxyId,$current.id,$agent,$child -ErrorAction SilentlyContinue)) { throw 'Stop leaked processes.' }
} catch {
    if ($probeFolder) { Get-Content "$probeFolder\probe.err" -Tail 20 -ErrorAction SilentlyContinue | Out-Host }
    Get-ChildItem -LiteralPath $state -Recurse -File | Where-Object Extension -In '.err','.log' | ForEach-Object {
        Write-Host $_.FullName
        Get-Content -LiteralPath $_.FullName -Tail 20 | Out-Host
    }
    throw
} finally {
    [IO.File]::Delete($warming)
    [IO.File]::Delete((Join-Path $Directory 'hold-work'))
    [IO.File]::WriteAllText((Join-Path $Directory 'finish'), 'finish')
    if ($client) { $client.Dispose() }
    if ($monitor -and !$monitor.HasExited) {
        [IO.File]::WriteAllText("$probeFolder\stop-probes", 'stop')
        $null = $monitor.WaitForExit(10000)
    }
    if ((Test-Path -LiteralPath $receipt) -or (Test-Path -LiteralPath $proxy) -or
        (Test-Path -LiteralPath (Join-Path $state 'agent.json'))) { Invoke-Launcher stop }
}
