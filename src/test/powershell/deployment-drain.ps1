param([string]$Directory, [switch]$FullLifecycle)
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

function Stop-Fixture {
    # Keep handles to the exact processes. Windows can reuse their IDs during the next upgrade.
    $owners = Get-Process -Id $proxyId,$current.id,$agent
    try {
        foreach ($owner in $owners) { $null = $owner.Handle }
        Invoke-Launcher stop
        foreach ($owner in $owners) {
            if (!$owner.HasExited) { throw "Stop leaked $($owner.ProcessName) PID $($owner.Id)." }
        }
        foreach ($file in $receipt, $proxy, $pending, (Join-Path $state 'agent.json')) {
            if (Test-Path -LiteralPath $file) { throw "Stale receipt $file." }
        }
    } finally {
        foreach ($owner in $owners) { $owner.Dispose() }
    }
}

function Wait-For($description, [scriptblock]$condition) {
    $deadline = [DateTime]::UtcNow.AddSeconds(125)
    while (!(& $condition)) {
        if ([DateTime]::UtcNow -ge $deadline) { throw "Timed out waiting for $description." }
        Start-Sleep -Milliseconds 150
    }
}

function Get-Record($file) {
    # The launcher replaces receipts atomically. Let it retire the file while we read it.
    $share = [IO.FileShare]::ReadWrite -bor [IO.FileShare]::Delete
    for ($attempt = 0; ; $attempt++) {
        try {
            $stream = [IO.File]::Open($file, 'Open', 'Read', $share)
            break
        } catch [IO.FileNotFoundException], [IO.DirectoryNotFoundException] {
            return
        } catch [IO.IOException] {
            if ($attempt -ge 5 -or ($_.Exception.HResult -band 65535) -ne 32) { throw }
            Start-Sleep -Milliseconds 20
        }
    }
    $reader = [IO.StreamReader]::new($stream, [Text.Encoding]::UTF8)
    try { $reader.ReadToEnd() | ConvertFrom-Json } finally { $reader.Dispose() }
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
    '@echo off', 'if exist ..\fail-build exit /b 3',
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
    $board = [IO.Directory]::CreateDirectory((Join-Path $env:CANAI_RUNTIME_DIR 'boards/fixture'))
    $registration = Join-Path $board.FullName 'checkout'
    Invoke-Git $registration init -b test
    $origin = Invoke-Git $checkout config --get remote.origin.url
    [IO.File]::WriteAllLines((Join-Path $board.FullName 'settings.yml'), @('id: fixture','name: Fixture',"gitPath: $origin"))
    [IO.File]::WriteAllLines((Join-Path $registration '.canai/board-settings.yml'), @('testingBranch: test', 'deploymentBranch: main'))
    $legacy = Join-Path $Directory 'legacy'
    if ($FullLifecycle) { [IO.File]::WriteAllText($legacy, 'old interface') }
    Invoke-Launcher deploy
    [IO.File]::Delete($legacy)
    $original = Get-Record $receipt
    $proxyId = (Get-Record $proxy).id
    Assert-Serving $original
    if ($FullLifecycle) {
        # Keep the project command independent from the managed board's launcher button.
        $project = Join-Path $env:CANAI_RUNTIME_DIR 'boards/project'
        Invoke-Git $Directory init -b test (Join-Path $project 'checkout')
        [IO.File]::WriteAllLines((Join-Path $project 'settings.yml'), @('id: project','name: Project',"gitPath: $origin"))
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
    }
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
    $harness = Get-Process -Id $child
    $null = $harness.Handle
    $agent = (Get-Record (Join-Path $state 'agent.json')).id
    Start-Probes 1
    Invoke-Git $publisher commit --allow-empty -m 'Begin ordinary handover'
    [IO.File]::WriteAllText($warming, 'wait')
    Invoke-Launcher queue
    Wait-For 'listening candidate' {
        $candidate = Get-Record $pending
        if (!$candidate) { return $false }
        try { return (Invoke-RestMethod "http://127.0.0.1:$($candidate.port)/restart/status").status.phase -eq 'RESTARTING' }
        catch { return $false }
    }
    # Open the socket after startup to avoid an idle timeout. The warming marker still blocks preparation.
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
    Assert-Serving $original
    $bytes = [Text.Encoding]::ASCII.GetBytes('one')
    # Only the explicit slow-client probe crosses the actual server and hook timeouts.
    foreach ($byte in $bytes) {
        if ($FullLifecycle) {
            Start-Sleep -Seconds 11
            Assert-Serving $original
        }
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
    if ($current.agent -ne $agent -or $harness.HasExited) {
        throw 'Deployment replaced the service or interrupted the harness.'
    }
    if ($FullLifecycle) {
        . "$PSScriptRoot/deployment-recovery.ps1"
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
    Stop-Fixture
    if (!$harness.HasExited) { throw "Stop leaked harness PID $child." }
    if ($FullLifecycle) {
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
        Stop-Fixture
    }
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
    if ($harness) { $harness.Dispose() }
    if ($client) { $client.Dispose() }
    if ($monitor -and !$monitor.HasExited) {
        [IO.File]::WriteAllText("$probeFolder\stop-probes", 'stop')
        $null = $monitor.WaitForExit(10000)
    }
    if ((Test-Path -LiteralPath $receipt) -or (Test-Path -LiteralPath $proxy) -or
        (Test-Path -LiteralPath (Join-Path $state 'agent.json'))) { Invoke-Launcher stop }
}
