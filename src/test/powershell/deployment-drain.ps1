param([string]$Directory)
$ErrorActionPreference = 'Stop'
$publisher = Join-Path $Directory 'publisher'
$checkout = Join-Path $Directory 'test checkout'
$state = Join-Path $Directory 'launcher state'
$receipt = Join-Path $state 'running.json'
$env:CANAI_FIXTURE_JAR = Join-Path $Directory 'fixture.jar'
$env:CANAI_CODEX_EXECUTABLE = Join-Path $Directory 'missing-codex.exe'
$probe = [Net.Sockets.TcpListener]::new([Net.IPAddress]::Loopback, 0)
$probe.Start()
try { $port = $probe.LocalEndpoint.Port } finally { $probe.Stop() }
$url = "http://127.0.0.1:$port/markdown/preview"
$launcher = (Resolve-Path 'scripts/restart-test.ps1').ProviderPath
$options = @('-Source', $checkout, '-StateDirectory', $state, '-Port', $port)

function Invoke-Git($where) {
    $output = & git.exe -c core.hooksPath=NUL -C $where @args
    if ($LASTEXITCODE) { throw "Fixture Git failed: $args" }
    $output
}

function Invoke-Launcher($action) {
    & powershell.exe -NoProfile -NonInteractive -ExecutionPolicy Bypass -File $launcher -Action $action @options
    if ($LASTEXITCODE) { throw "Launcher failed: $action" }
}

function Wait-For($description, [scriptblock]$condition) {
    $deadline = [DateTime]::UtcNow.AddSeconds(40)
    while (!(& $condition)) {
        if ([DateTime]::UtcNow -ge $deadline) { throw "Timed out waiting for $description." }
        Start-Sleep -Milliseconds 200
    }
}

function Preview-Status {
    try {
        (Invoke-WebRequest $url -UseBasicParsing -Method Post -ContentType text/plain -Body 'probe' -TimeoutSec 3).StatusCode
    } catch [Net.WebException] {
        if ($_.Exception.Response) { return [int]$_.Exception.Response.StatusCode }
        return 0
    }
}

Invoke-Git $Directory init -b test $publisher
Invoke-Git $publisher config user.email test@example.invalid
Invoke-Git $publisher config user.name Fixture
[IO.File]::WriteAllLines((Join-Path $publisher 'mvnw.cmd'), @(
    '@echo off', 'if not exist target mkdir target', 'copy /y "%CANAI_FIXTURE_JAR%" target\fixture-1.jar >nul'))
[IO.File]::WriteAllText((Join-Path $publisher 'pom.xml'), '<project><artifactId>fixture</artifactId><version>1</version></project>')
Invoke-Git $publisher add .
Invoke-Git $publisher commit -m 'Initial test version'
Invoke-Git $Directory clone $publisher $checkout
Invoke-Launcher install
$client = $null
try {
    Invoke-Launcher deploy
    $original = Get-Content -Raw -LiteralPath $receipt | ConvertFrom-Json
    $settings = Invoke-WebRequest "http://127.0.0.1:$port/settings" -UseBasicParsing -TimeoutSec 10
    $logs = Split-Path -Parent $original.jar
    if (!([Net.WebUtility]::HtmlDecode($settings.Content)).Contains($logs) -or
        !(Test-Path -LiteralPath (Join-Path $logs 'app.log')) -or
        !(Test-Path -LiteralPath (Join-Path $logs 'app-errors.log'))) {
        throw 'App settings must identify the folder receiving the launcher output.'
    }
    $client = [Net.Sockets.TcpClient]::new('127.0.0.1', $port)
    $client.ReceiveTimeout = 20000
    $stream = $client.GetStream()
    $reader = [IO.StreamReader]::new($stream, [Text.Encoding]::ASCII)
    $headers = @('POST /markdown/preview HTTP/1.1', "Host: 127.0.0.1:$port", 'Content-Type: text/plain',
        'Content-Length: 4', 'Expect: 100-continue', 'Connection: close', '', '') -join [Environment]::NewLine
    $bytes = [Text.Encoding]::ASCII.GetBytes($headers)
    $stream.Write($bytes, 0, $bytes.Length)
    if ($reader.ReadLine() -notmatch ' 100 ') { throw 'Jetty did not accept the held write.' }
    while ($reader.ReadLine()) { }

    Invoke-Launcher queue
    Wait-For 'new writes to receive HTTP 503' { (Preview-Status) -eq 503 }
    Invoke-Git $publisher commit --allow-empty -m 'Ticket finished during drain'
    $latest = Invoke-Git $publisher rev-parse HEAD
    Invoke-Launcher queue
    $bytes = [Text.Encoding]::ASCII.GetBytes('done')
    # Keep the admitted request active beyond the hook and JVM-exit timeouts.
    for ($i = 0; $i -lt $bytes.Length - 1; $i++) {
        $stream.WriteByte($bytes[$i])
        Start-Sleep -Seconds 11
    }
    $stream.WriteByte($bytes[-1])
    if ($reader.ReadLine() -notmatch ' 200 ') { throw 'The admitted write was interrupted.' }
    if (!$reader.ReadToEnd().Contains('done')) { throw 'Missing response to the admitted write.' }
    $client.Dispose()

    Wait-For 'both hook requests to share the restart' {
        Get-ChildItem -LiteralPath $state -Filter 'deploy-*.log' | Select-String 'overlapping deployment already started'
    }
    $current = Get-Content -Raw -LiteralPath $receipt | ConvertFrom-Json
    if ($current.commit -cne $latest -or $current.id -eq $original.id -or (Preview-Status) -ne 200) {
        throw 'Expected a new Canai instance serving the revision published during drain.'
    }
    Invoke-Launcher stop
    if (Test-Path -LiteralPath $receipt) { throw 'Expected stop to clear the process receipt.' }
} catch {
    Get-ChildItem -LiteralPath $state -Recurse -File -Include '*.err','*.log' | ForEach-Object {
        Write-Host $_.FullName
        Get-Content -LiteralPath $_.FullName -Tail 20 | Out-Host
    }
    throw
} finally {
    if ($client) { $client.Dispose() }
    if (Test-Path -LiteralPath $receipt) { Invoke-Launcher stop }
}
