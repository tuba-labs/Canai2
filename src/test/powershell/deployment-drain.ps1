param([string]$Directory)
$ErrorActionPreference = 'Stop'
$publisher = Join-Path $Directory 'publisher'
$checkout = Join-Path $Directory 'test checkout'
$state = Join-Path $Directory 'launcher state'
$receipt = Join-Path $state 'running.json'
$pending = Join-Path $state 'pending.json'
$proxy = Join-Path $state 'proxy.json'
$warming = Join-Path $Directory 'warming'
$env:CANAI_FIXTURE_JAR = Join-Path $Directory 'fixture.jar'
# Satisfy setup without a real agent. Quota checks simply exit without a reply.
$env:CANAI_CODEX_EXECUTABLE = Join-Path $env:SystemRoot 'System32/where.exe'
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
        if ($monitor.HasExited) { throw "Probe failed: $(Get-Content "$folder\probe.err")" }
        Test-Path -LiteralPath "$folder\probes-ready"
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
    'if not exist target mkdir target', 'copy /y "%CANAI_FIXTURE_JAR%" target\fixture-1.jar >nul'))
[IO.File]::WriteAllText((Join-Path $publisher 'pom.xml'), '<project><artifactId>fixture</artifactId><version>1</version></project>')
Invoke-Git $publisher add .
Invoke-Git $publisher commit -m 'Initial test version'
Invoke-Git $Directory clone $publisher $checkout
$null = [IO.Directory]::CreateDirectory($state)
Get-ChildItem 'target/caddy_*_windows_*.zip' | Copy-Item -Destination $state
Invoke-Launcher install
$launcher = Join-Path $state 'restart-test.ps1'
try {
    Invoke-Launcher deploy
    $original = Get-Record $receipt
    $proxyId = (Get-Record $proxy).id
    Assert-Serving $original
    $board = [IO.Directory]::CreateDirectory((Join-Path $env:CANAI_RUNTIME_DIR 'boards/fixture'))
    $null = [IO.Directory]::CreateDirectory((Join-Path $board.FullName 'checkout'))
    [IO.File]::WriteAllLines((Join-Path $board.FullName 'settings.yml'), @('id: fixture','name: Fixture','gitPath: fixture'))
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
    [IO.File]::Delete($warming)
    Wait-For 'admitted request drain' {
        Get-ChildItem -LiteralPath $state -Filter 'deploy-*.log' | Select-String 'Finishing admitted work'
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
    if ($reader.ReadLine() -notmatch ' 200 ' -or !$reader.ReadToEnd().Contains('done')) {
        throw 'Admitted write was interrupted.'
    }
    $client.Dispose()

    Wait-For 'both hook requests to share the restart' {
        Get-ChildItem -LiteralPath $state -Filter 'deploy-*.log' | Select-String 'overlapping deployment already started'
    }
    Get-ChildItem -LiteralPath $state -Filter 'deploy-*.log' |
        Select-String 'Write pause' | ForEach-Object { $_.Line }
    Complete-Probes
    $current = Get-Record $receipt
    if ($current.commit -cne $latest -or $current.id -eq $original.id) { throw 'Wrong deployed commit.' }
    Assert-Serving $current
    Assert-Mcp
    Start-Probes 2
    Invoke-Launcher deploy
    Complete-Probes
    $current = Get-Record $receipt
    Assert-Serving $current
    Assert-Mcp

    foreach ($fault in 'fail-build','fail-ready','fail-activation') {
        $marker = Join-Path $Directory $fault
        [IO.File]::WriteAllText($marker, 'fail')
        Invoke-Launcher deploy $true
        [IO.File]::Delete($marker)
        Assert-Serving $current
        if (Test-Path -LiteralPath $pending) { throw "Leaked candidate after $fault." }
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
    Invoke-Launcher stop
    foreach ($file in $receipt, $proxy, $pending) {
        if (Test-Path -LiteralPath $file) { throw "Stale receipt $file." }
    }
    if ((Get-Process -Id $proxyId,$current.id -ErrorAction SilentlyContinue)) { throw 'Stop leaked processes.' }
} catch {
    Get-ChildItem -LiteralPath $state -Recurse -File | Where-Object Extension -In '.err','.log' | ForEach-Object {
        Write-Host $_.FullName
        Get-Content -LiteralPath $_.FullName -Tail 20 | Out-Host
    }
    throw
} finally {
    [IO.File]::Delete($warming)
    if ($client) { $client.Dispose() }
    if ($monitor -and !$monitor.HasExited) {
        [IO.File]::WriteAllText("$probeFolder\stop-probes", 'stop')
        $null = $monitor.WaitForExit(10000)
    }
    if ((Test-Path -LiteralPath $receipt) -or (Test-Path -LiteralPath $proxy)) { Invoke-Launcher stop }
}
