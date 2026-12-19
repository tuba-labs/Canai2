param(
    [ValidateSet('install', 'queue', 'deploy', 'stop')][string]$Action = 'queue',
    [string]$Source = '',
    [string]$Branch = 'test',
    [ValidateRange(1, 65535)][int]$Port = 8081,
    [string]$StateDirectory = '',
    [long]$QueuedAtTicks = 0
)

$ErrorActionPreference = 'Stop'
if (!$Source) { $Source = Split-Path -Parent $PSScriptRoot }
$checkout = (Resolve-Path -LiteralPath $Source).ProviderPath
if (!$StateDirectory) {
    $sha = [Security.Cryptography.SHA256]::Create()
    try {
        $bytes = [Text.Encoding]::UTF8.GetBytes($checkout.ToUpperInvariant())
        $key = [BitConverter]::ToString($sha.ComputeHash($bytes)).Replace('-', '').Substring(0, 16)
    } finally { $sha.Dispose() }
    $StateDirectory = Join-Path $env:LOCALAPPDATA "Canai2\test-deploy\$key"
}
$state = [IO.Path]::GetFullPath($StateDirectory)
$installed = Join-Path $state 'restart-test.ps1'
$receipt = Join-Path $state 'running.json'
$shell = Join-Path $env:SystemRoot 'System32\WindowsPowerShell\v1.0\powershell.exe'
$java = if ($env:JAVA_HOME) { Join-Path $env:JAVA_HOME 'bin\java.exe' } else { 'java.exe' }

function Quote-Argument([string]$value) {
    '"' + ($value -replace '(\\+)$', '$1$1') + '"'
}

function Invoke-Git {
    $result = git -C $checkout @args
    if ($LASTEXITCODE -ne 0) { throw "Git failed with exit code $LASTEXITCODE." }
    $result
}

function Update-Checkout {
    $null = Invoke-Git check-ref-format "refs/heads/$Branch"
    if ($Branch.StartsWith('-')) { throw 'Expected a branch name.' }
    if (Invoke-Git status --porcelain --untracked-files=no) {
        throw 'Save tracked changes before deploying the test branch.'
    }
    $upstream = "refs/remotes/origin/$Branch"
    Invoke-Git fetch --no-tags origin "refs/heads/${Branch}:$upstream" | Out-Host
    git -C $checkout show-ref --verify --quiet "refs/heads/$Branch"
    if ($LASTEXITCODE -eq 0) {
        git -C $checkout merge-base --is-ancestor "refs/heads/$Branch" $upstream
        if ($LASTEXITCODE -ne 0) { throw "Local $Branch has unpublished or divergent commits." }
        Invoke-Git switch --no-overwrite-ignore $Branch | Out-Host
        Invoke-Git merge --ff-only --no-overwrite-ignore $upstream | Out-Host
    } else {
        Invoke-Git switch --no-overwrite-ignore -c $Branch --track "origin/$Branch" | Out-Host
    }
    Invoke-Git rev-parse HEAD
}

function Build-Release($commit) {
    $release = [IO.Directory]::CreateDirectory((Join-Path $state "releases/$commit-$([guid]::NewGuid().ToString('N'))")).FullName
    Push-Location -LiteralPath $checkout
    try {
        & .\mvnw.cmd -B -ntp '-DskipTests' clean package | Out-Host
        if ($LASTEXITCODE -ne 0) { throw "Maven package failed with exit code $LASTEXITCODE." }
        [xml]$pom = Get-Content -LiteralPath pom.xml -Raw
        $name = "$($pom.project.artifactId)-$($pom.project.version).jar"
        $artifact = Join-Path $release $name
        Copy-Item -LiteralPath (Join-Path $checkout "target/$name") -Destination $artifact
        [pscustomobject]@{ Jar = $artifact; Directory = $release; Commit = $commit }
    } finally { Pop-Location }
}

function Get-ManagedApp {
    if (!(Test-Path -LiteralPath $receipt -PathType Leaf)) { return }
    $saved = Get-Content -LiteralPath $receipt -Raw | ConvertFrom-Json
    $process = Get-Process -Id $saved.id -ErrorAction SilentlyContinue
    if ($process -and $process.ProcessName -eq 'java' -and
        $process.StartTime.ToUniversalTime().Ticks -eq [long]$saved.started) {
        $null = $process.Handle
        [pscustomobject]@{ Process = $process; Jar = $saved.jar; Port = $saved.port; Commit = $saved.commit }
    }
}

function Stop-ManagedApp($app) {
    if (!$app) { return }
    if ($app.Process.HasExited) { throw 'Canai exited before the launcher could drain it.' }
    $stopper = Join-Path $state 'StopCanai.java'
    & $java --add-modules jdk.attach $stopper ([string]$app.Process.Id) | Out-Host
    if ($LASTEXITCODE -ne 0) { throw 'Canai did not confirm that active work finished. See the launcher error log.' }
    if (!$app.Process.WaitForExit(30000)) {
        throw "Canai PID $($app.Process.Id) did not shut down."
    }
    [IO.File]::Delete($receipt)
}

function Test-Port($portNumber) {
    $socket = [Net.Sockets.TcpClient]::new()
    try {
        $socket.Connect('127.0.0.1', $portNumber)
        $true
    } catch [Net.Sockets.SocketException] { $false }
    finally { $socket.Dispose() }
}

function Start-App($jar, $portNumber, $logs, $commit) {
    if (Test-Port $portNumber) { throw "Port $portNumber is already in use." }
    $arguments = @('-jar', (Quote-Argument $jar), "--server.port=$portNumber",
        '--spring.application.admin.enabled=true', '--spring.jmx.enabled=true',
        (Quote-Argument "--canai.console-log-directory=$logs"))
    $process = Start-Process -FilePath $java -ArgumentList $arguments -WorkingDirectory $checkout `
        -WindowStyle Hidden -RedirectStandardOutput (Join-Path $logs 'app.log') `
        -RedirectStandardError (Join-Path $logs 'app-errors.log') -PassThru
    $ready = $false
    try {
        $identity = @{ id = $process.Id; started = [string]$process.StartTime.ToUniversalTime().Ticks
            jar = $jar; port = $portNumber; commit = $commit }
        $identity | ConvertTo-Json | Set-Content -LiteralPath $receipt -Encoding UTF8
        $deadline = [DateTime]::UtcNow.AddMinutes(2)
        while (!$process.WaitForExit(250) -and [DateTime]::UtcNow -lt $deadline) {
            if (Test-Port $portNumber) {
                Write-Host "Canai is listening on port $portNumber (PID $($process.Id))."
                $ready = $true
                return
            }
        }
        throw "Canai did not start. See $logs."
    } finally {
        if (!$ready) {
            if (!$process.HasExited) {
                $process.Kill()
                $process.WaitForExit()
            }
            [IO.File]::Delete($receipt)
        }
        $process.Dispose()
    }
}

function Deploy {
    $old = Get-ManagedApp
    if ((!$old -or $old.Port -ne $Port) -and (Test-Port $Port)) {
        throw "Port $Port belongs to an app outside this launcher. Stop it before the first deployment."
    }
    $commit = Update-Checkout
    if ($QueuedAtTicks -and $old -and $old.Port -eq $Port -and $old.Commit -ceq $commit -and
        $old.Process.StartTime.ToUniversalTime().Ticks -ge $QueuedAtTicks) {
        Write-Host "An overlapping deployment already started Canai at $commit."
        return
    }
    $release = Build-Release $commit
    Stop-ManagedApp $old
    try {
        if ($old) {
            $latest = Update-Checkout
            if ($latest -cne $commit) {
                Write-Host "$Branch advanced while Canai was finishing work. Building $latest."
                $release = Build-Release $latest
            }
        }
        Start-App $release.Jar $Port $release.Directory $release.Commit
    }
    catch {
        $failure = $_
        if ($old -and !(Test-Port $old.Port)) {
            $rollback = [IO.Directory]::CreateDirectory((Join-Path $release.Directory 'rollback')).FullName
            Start-App $old.Jar $old.Port $rollback $old.Commit
            Write-Warning 'Restored the previous Canai JAR.'
        }
        throw $failure
    }
}

try {
    $null = [IO.Directory]::CreateDirectory($state)
    if ($Action -eq 'install') {
        if ($PSCommandPath -ne $installed) {
            Copy-Item -LiteralPath $PSCommandPath -Destination $installed -Force
            Copy-Item -LiteralPath (Join-Path $PSScriptRoot 'StopCanai.java') -Destination $state -Force
        }
        $pathArguments = "-File $(Quote-Argument $installed) -Source $(Quote-Argument $checkout)"
        $settings = "-Branch $(Quote-Argument $Branch) -Port $Port -StateDirectory $(Quote-Argument $state)"
        Write-Host "powershell.exe -NoProfile -NonInteractive -ExecutionPolicy Bypass $pathArguments $settings"
        exit 0
    }
    if (!(Test-Path -LiteralPath $installed -PathType Leaf)) {
        throw 'Run restart-test.ps1 -Action install first.'
    }
    if ($Action -eq 'queue') {
        $job = Join-Path $state ("deploy-" + [guid]::NewGuid().ToString('N'))
        $arguments = @('-NoProfile', '-NonInteractive', '-ExecutionPolicy', 'Bypass', '-File',
            (Quote-Argument $installed), '-Action', 'deploy', '-Source', (Quote-Argument $checkout),
            '-Branch', (Quote-Argument $Branch), '-Port', $Port,
            '-StateDirectory', (Quote-Argument $state), '-QueuedAtTicks', ([DateTime]::UtcNow.Ticks))
        $env:GIT_TERMINAL_PROMPT = '0'
        $env:GCM_INTERACTIVE = 'Never'
        Start-Process -FilePath $shell -ArgumentList $arguments -WorkingDirectory $checkout `
            -WindowStyle Hidden -RedirectStandardOutput "$job.log" -RedirectStandardError "$job.err"
        Write-Host "Queued deployment of $Branch. See $job.log and $job.err."
        exit 0
    }
    $lock = $null
    while (!$lock) {
        try { $lock = [IO.File]::Open((Join-Path $state 'deploy.lock'), 'OpenOrCreate', 'ReadWrite', 'None') }
        catch [IO.IOException] {
            # An active deployment can be waiting for a long-running ticket.
            if (($_.Exception.GetBaseException().HResult -band 0xffff) -ne 32) { throw }
            Start-Sleep -Seconds 1
        }
    }
    try {
        if ($Action -eq 'stop') { Stop-ManagedApp (Get-ManagedApp) } else { Deploy }
    } finally { $lock.Dispose() }
} catch {
    [Console]::Error.WriteLine($_.Exception.Message)
    exit 1
}
