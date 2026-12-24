param(
    [ValidateSet('install', 'queue', 'check', 'deploy', 'stop', 'upgrade-agent')][string]$Action = 'queue',
    [ValidatePattern('^[A-Za-z0-9][A-Za-z0-9_-]{0,63}$')][string]$BoardId,
    [string]$Owner,
    [string]$ExpectedOrigin,
    [string]$Source = '',
    [string]$Branch = 'test',
    [ValidateRange(1, 65535)][int]$Port = 8081,
    [string]$StateDirectory = '',
    [long]$QueuedAtTicks = 0
)

$ErrorActionPreference = 'Stop'
if ($Action -eq 'check') {
    # Application requests can only use the binding saved with this installed launcher.
    $StateDirectory = $PSScriptRoot
    $binding = Get-Content -LiteralPath (Join-Path $PSScriptRoot 'managed.json') -Raw -Encoding UTF8 | ConvertFrom-Json
    $Source = $binding.source
    $Branch = $binding.branch
    $Port = $binding.port
}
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
$managedFile = Join-Path $state 'managed.json'
$managed = $null
$receipt = Join-Path $state 'running.json'
$pending = Join-Path $state 'pending.json'
$retiring = Join-Path $state 'retiring.json'
$proxyReceipt = Join-Path $state 'proxy.json'
$agentReceipt = Join-Path $state 'agent.json'
$caddy = Join-Path $state 'caddy.exe'
. (Join-Path $PSScriptRoot 'canai-proxy.ps1')
. (Join-Path $PSScriptRoot 'canai-process.ps1')
. (Join-Path $PSScriptRoot 'canai-releases.ps1')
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

function Get-OriginDigest {
    $origin = Invoke-Git config --get remote.origin.url
    if (!$origin) { throw 'Configure the testing checkout origin.' }
    Get-Digest ([IO.MemoryStream]::new([Text.Encoding]::UTF8.GetBytes($origin)))
}

function Assert-Origin {
    if ($ExpectedOrigin -and $ExpectedOrigin -ne (Get-OriginDigest)) {
        throw 'The upgrade origin changed. Review the testing checkout.'
    }
    if ($managed -and $managed.origin -cne (Get-OriginDigest)) {
        throw 'The testing origin changed. Review the registration and reinstall the launcher.'
    }
}

function Update-Checkout {
    Assert-Origin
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

function Test-Port($portNumber) {
    $socket = [Net.Sockets.TcpClient]::new()
    try {
        $socket.Connect('127.0.0.1', $portNumber)
        $true
    } catch [Net.Sockets.SocketException] { $false }
    finally { $socket.Dispose() }
}

function Publish-Deployment($app, $old) {
    if ($old) { Write-Receipt $retiring $old.info }
    $app.info | Add-Member completed ([string][DateTime]::UtcNow.Ticks) -Force
    Write-Receipt $receipt $app.info
    [IO.File]::Delete($pending)
    if ($old) {
        Stop-App $old
        [IO.File]::Delete($retiring)
    }
}

function Repair-Route($owner, $proxy, $previousConfig) {
    if (!$proxy -or $proxy.Process.HasExited) {
        if (Test-Port $Port) { throw "Port $Port belongs to an app outside this launcher." }
        $proxy = Start-Proxy $owner.port
    } else {
        try {
            Assert-Route $Port $owner 'NORMAL'
            return
        } catch {
            $null = Get-ProxyConfiguration $proxy
            if (!$previousConfig) { $previousConfig = New-Configuration $proxy.info $owner.port }
            Set-Route $proxy $previousConfig
        }
    }
    Assert-Route $Port $owner 'NORMAL'
}

function Restore-Deployment($old, $app, $proxy, $previousConfig) {
    if ($app -and !$app.Process.HasExited) {
        $status = Invoke-Control $app 'status'
        if ($status -like 'ACTIVE *') {
            # A lost commit acknowledgement must never reopen the previous writer.
            Repair-Route $app $proxy
            Publish-Deployment $app $old
            return
        }
        if ($status -like 'ACTIVATED *') { Invoke-Control $app 'retire' }
    }
    if ($old) {
        $status = Invoke-Control $old 'status'
        if ($status -like 'PARKED *' -or $status -like 'DRAINING *') {
            Invoke-Control $old 'resume'
        }
        Repair-Route $old $proxy $previousConfig
    } elseif ($proxy) {
        Stop-Proxy $proxy
    }
    Stop-App $app
    [IO.File]::Delete($pending)
}

function Switch-Deployment($old, $app, $proxy) {
    $previousConfig = $null
    try {
        if ($proxy) {
            $previousConfig = Get-ProxyConfiguration $proxy
            $config = New-Configuration $proxy.info $app.port
        }
        $pause = [Diagnostics.Stopwatch]::StartNew()
        if ($old) { Invoke-Control $old 'relinquish' }
        Invoke-Control $app 'activate'
        if ($old) {
            $credentials = Invoke-Control $old 'export'
            if ($credentials) { Invoke-Control $app "import $credentials" }
        }
        $routing = [Diagnostics.Stopwatch]::StartNew()
        if ($proxy) { Set-Route $proxy $config } else { $proxy = Start-Proxy $app.port }
        Assert-Route $Port $app 'RESTARTING'
        $routing.Stop()
        Invoke-Control $app 'commit'
        $pause.Stop()
        Assert-Route $Port $app 'NORMAL'
        if ($old) {
            Write-Host "Route and verification $($routing.ElapsedMilliseconds) ms. Write pause $($pause.ElapsedMilliseconds) ms."
        }
    } catch {
        $failure = $_
        Restore-Deployment $old $app $proxy $previousConfig
        throw $failure
    }
    Publish-Deployment $app $old
}

function Deploy {
    $old = Get-Managed $receipt
    if ($Action -eq 'check' -and (!$old -or !$Owner -or $Owner -cne $old.info.instance -or
        $old.info.board -cne $managed.board -or $old.info.branch -cne $Branch -or
        $old.info.origin -cne $managed.origin)) {
        throw 'Deployment request no longer belongs to the running installation.'
    }
    $proxy = Get-Managed $proxyReceipt 'caddy'
    # Check the retained service even if no application build is needed.
    # Leave interrupted handovers to the normal reconciliation path below.
    if ($Action -eq 'check' -and $proxy -and !(Test-Path -LiteralPath $pending) -and
        !(Test-Path -LiteralPath $retiring)) {
        Assert-Origin
        $ref = "refs/heads/$Branch"
        $tip = Invoke-Git ls-remote --refs --exit-code origin $ref
        if ($tip -ceq "$($old.info.commit)`t$ref") {
            Assert-Route $Port $old 'NORMAL'
            Assert-RunningAgent $old
            Write-Host "Canai is current at $($old.info.commit)."
            return
        }
    }
    $app = $null
    $preparing = $false
    try {
        if ($old -and !$old.info.publicPort) { throw 'Run stop once to drain the legacy single-port launcher.' }
        if (($proxy -and $proxy.port -ne $Port) -or ($old -and $old.info.publicPort -ne $Port)) {
            throw 'Run stop before changing the public port.'
        }
        if (!$proxy -and (Test-Port $Port)) { throw "Port $Port belongs to an app outside this launcher." }
        $app = Get-Managed $pending
        if ($app -and $app.Process.Id -ne $old.Process.Id) {
            if ($app.info.publicPort -ne $Port) { throw 'Run stop before changing the public port.' }
            try { Restore-Deployment $old $app $proxy }
            finally { Disconnect-App $app; Disconnect-App $old }
            $old = Get-Managed $receipt
            $proxy = Get-Managed $proxyReceipt 'caddy'
        }
        $app = $null
        [IO.File]::Delete($pending)
        $previous = Get-Managed $retiring
        if ($previous -and $previous.Process.Id -ne $old.Process.Id) { Stop-App $previous }
        [IO.File]::Delete($retiring)
        if ($old) {
            Restore-Deployment $old $null $proxy
            $proxy = Get-Managed $proxyReceipt 'caddy'
        }
        $commit = Update-Checkout
        if (($Action -eq 'check' -or $QueuedAtTicks) -and $old -and $old.info.commit -ceq $commit) {
            Assert-RunningAgent $old
            if ($QueuedAtTicks -and [long]$old.info.completed -ge $QueuedAtTicks) {
                Write-Host "An overlapping deployment already started Canai at $commit."
            } else {
                Write-Host "Canai is current at $commit."
            }
            return
        }
        $app = Start-Standby (Build-Release $commit)
        if ($old) {
            Write-Host 'Finishing admitted work.'
            $preparing = $true
            Invoke-Control $old 'prepare'
            while (($latest = Update-Checkout) -cne $commit) {
                Write-Host "$Branch advanced while Canai was finishing work. Building $latest."
                Stop-App $app
                [IO.File]::Delete($pending)
                $commit = $latest
                $app = Start-Standby (Build-Release $commit)
            }
        }
        $preparing = $false
        Switch-Deployment $old $app $proxy
    } catch {
        $failure = $_
        if ($preparing) { Restore-Deployment $old $app $proxy }
        throw $failure
    } finally {
        Disconnect-App $old
        Disconnect-App $app
    }
}

function Write-Upgrade($phase, $app) {
    Write-Receipt (Join-Path $state 'upgrade.json') ([pscustomobject]@{
        phase=$phase; instance=$app.info.instance; commit=$app.info.commit; agent=$app.info.agent
    })
}

function Assert-UpgradeOwner($old) {
    $proxy = Get-Managed $proxyReceipt 'caddy'
    $agent = Get-Managed $agentReceipt
    if (!$old -or !$proxy -or !$agent -or !$ExpectedOrigin -or
        $old.info.instance -cne $Owner -or $old.info.publicPort -ne $Port -or $proxy.port -ne $Port -or
        $old.info.agent -ne $agent.Process.Id -or $agent.info.protocol -ne 1 -or
        $old.info.board -cne $managed.board -or
        ($old.info.branch -and $old.info.branch -cne $Branch) -or
        ($old.info.origin -and $old.info.origin -ne $ExpectedOrigin) -or
        (Test-Path -LiteralPath $pending) -or (Test-Path -LiteralPath $retiring)) {
        throw 'Stale or incomplete upgrade binding. Reconcile the installed deployment first.'
    }
    Assert-Origin
    if ((Invoke-Git symbolic-ref --short HEAD) -cne $Branch) { throw 'Testing branch changed.' }
    $null = Invoke-Git merge-base --is-ancestor $old.info.commit HEAD
    if ((Invoke-Control $old 'status') -cne "ACTIVE $Owner") { throw 'Expected the active owner.' }
    Assert-Route $Port $old 'NORMAL'
    $null = Get-ProxyConfiguration $proxy
    Install-Caddy
}

function Upgrade-Agent {
    $old = Get-Managed $receipt
    $app = $null
    $preparing = $false
    try {
        if ($Owner) { Assert-UpgradeOwner $old }
        Write-Upgrade 'draining' $old
        if ($old -and $old.info.agent) {
            $preparing = $true
            Invoke-Control $old 'prepareStop'
        }
        # Build after the full drain. Keep the old route recoverable through fetch and build.
        Write-Upgrade 'building' $old
        $commit = Update-Checkout
        do {
            $release = Build-Release $commit
            Assert-StandbySupport $release.Jar
            $commit = Update-Checkout
        } while ($commit -cne $release.Commit)
        $preparing = $false
        Disconnect-App $old
        Stop-Deployment
        $app = Start-Standby $release
        Switch-Deployment $null $app $null
        $running = Get-Managed $receipt
        $agent = Get-Managed $agentReceipt
        if (!$running -or !$agent -or $running.info.instance -cne $app.info.instance -or
            $running.info.commit -cne $commit -or $running.info.jar -ne $release.Jar -or
            $agent.info.jar -ne $release.Jar -or
            (Invoke-Control $app 'status') -cne "ACTIVE $($app.info.instance)") {
            throw 'Could not verify the replacement release. Inspect the running receipts.'
        }
        Assert-Route $Port $app 'NORMAL'
        Assert-RunningAgent $app
        Write-Upgrade 'verified' $app
        Write-Host "Verified Canai and agent at $commit."
    } catch {
        $failure = $_
        try {
            if ($preparing) { Restore-Deployment $old $null (Get-Managed $proxyReceipt 'caddy') }
        } finally { Write-Upgrade 'failed' $old }
        throw $failure
    } finally {
        Disconnect-App $old
        Disconnect-App $app
    }
}

function Stop-Deployment {
    foreach ($path in $pending, $retiring, $receipt) {
        Stop-App (Get-Managed $path)
        [IO.File]::Delete($path)
    }
    Stop-Proxy (Get-Managed $proxyReceipt 'caddy')
    Stop-AgentService
}

try {
    $null = [IO.Directory]::CreateDirectory($state)
    if ($Action -eq 'install') {
        Install-Caddy
        if ($PSCommandPath -ne $installed) {
            Copy-Item -LiteralPath $PSCommandPath -Destination $installed -Force
            foreach ($file in 'StopCanai.java','canai-proxy.ps1','canai-process.ps1','canai-releases.ps1') {
                Copy-Item -LiteralPath (Join-Path $PSScriptRoot $file) -Destination $state -Force
            }
        }
        $pathArguments = "-File $(Quote-Argument $installed) -Source $(Quote-Argument $checkout)"
        $settings = "-Branch $(Quote-Argument $Branch) -Port $Port -StateDirectory $(Quote-Argument $state)"
        if ($BoardId) {
            $null = Invoke-Git check-ref-format "refs/heads/$Branch"
            Write-Receipt $managedFile ([pscustomobject]@{
                source=$checkout; branch=$Branch; port=$Port; board=$BoardId; origin=(Get-OriginDigest)
            })
        }
        if (Test-Path -LiteralPath $managedFile) {
            $settings += ' -Action deploy'
        }
        Write-Host "powershell.exe -NoProfile -NonInteractive -ExecutionPolicy Bypass $pathArguments $settings"
        exit 0
    }
    if (!(Test-Path -LiteralPath $installed -PathType Leaf)) {
        throw 'Run restart-test.ps1 -Action install first.'
    }
    if ($Action -ne 'stop' -and (Test-Path -LiteralPath $managedFile)) {
        $managed = Get-Content -LiteralPath $managedFile -Raw -Encoding UTF8 | ConvertFrom-Json
        if ($Action -eq 'queue') {
            throw 'Disable the legacy deployment hook. Use Deploy now or automatic test deployments.'
        }
        if (!$managed.board -or $managed.source -ne $checkout -or
            $managed.branch -cne $Branch -or $managed.port -ne $Port) {
            throw 'Review the managed deployment settings and reinstall before changing them.'
        }
    }
    if ($Action -eq 'check' -and !$managed) { throw 'No managed testing installation.' }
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
            if ($Action -eq 'check' -or ($Action -eq 'upgrade-agent' -and $Owner)) { exit 2 }
            Start-Sleep -Seconds 1
        }
    }
    try {
        if ($Action -eq 'stop') { Stop-Deployment }
        else {
            if ($Action -eq 'upgrade-agent') { Upgrade-Agent }
            else { Deploy }
            # Only after all verification and retirement, still under deploy.lock.
            Remove-ObsoleteReleaseJars
        }
    } finally { $lock.Dispose() }
} catch {
    [Console]::Error.WriteLine($_.Exception.Message)
    [Console]::Error.WriteLine($_.ScriptStackTrace)
    exit 1
}
