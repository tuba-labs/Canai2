function Write-Receipt($path, $info) {
    $temp = "$path.$([guid]::NewGuid()).tmp"
    [IO.File]::WriteAllText($temp, ($info | ConvertTo-Json))
    if (Test-Path -LiteralPath $path) { [IO.File]::Replace($temp, $path, "$temp.old"); [IO.File]::Delete("$temp.old") }
    else { [IO.File]::Move($temp, $path) }
}

function Save-Identity($path, $info, $process) {
    $info | Add-Member id $process.Id
    $info | Add-Member started ([string]$process.StartTime.ToUniversalTime().Ticks)
    Write-Receipt $path $info
}

function Get-Managed($path, $name = 'java') {
    if (!(Test-Path -LiteralPath $path -PathType Leaf)) { return }
    $saved = Get-Content -LiteralPath $path -Raw -Encoding UTF8 | ConvertFrom-Json
    $process = Get-Process -Id $saved.id -ErrorAction SilentlyContinue
    if ($process -and $process.ProcessName -eq $name -and
        $process.StartTime.ToUniversalTime().Ticks -eq [long]$saved.started) {
        $null = $process.Handle
        if ($name -eq 'caddy' -and ($process.Path -ne $caddy -or $saved.exe -ne $caddy)) {
            throw 'Unexpected proxy executable.'
        }
        [pscustomobject]@{ Process=$process; info=$saved; control=$null; port=$saved.port; admin=$saved.admin }
    }
}

function New-PrivatePort {
    do {
        $listener = [Net.Sockets.TcpListener]::new([Net.IPAddress]::Loopback, 0)
        $listener.Start()
        try { $number = $listener.LocalEndpoint.Port } finally { $listener.Stop() }
    } while ($number -eq $Port)
    $number
}

function Connect-App($app) {
    if ($app.Process.HasExited) { throw 'Canai exited before attachment.' }
    $start = [Diagnostics.ProcessStartInfo]::new()
    $start.FileName = $java
    $start.Arguments = "--add-modules jdk.attach $(Quote-Argument (Join-Path $PSScriptRoot 'StopCanai.java')) $($app.Process.Id) control"
    $start.CreateNoWindow = $true
    $start.UseShellExecute = $false
    $start.RedirectStandardInput = $true
    $start.RedirectStandardOutput = $true
    $app.control = [Diagnostics.Process]::Start($start)
}

function Disconnect-App($app) {
    if ($app.control) {
        $app.control.StandardInput.Close()
        $app.control.WaitForExit()
        $app.control.Dispose()
        $app.control = $null
    }
}

function Invoke-Control($app, $command) {
    if (!$app.control -or $app.control.HasExited) { Connect-App $app }
    $app.control.StandardInput.WriteLine($command)
    $reply = $app.control.StandardOutput.ReadLine()
    if ($reply -eq 'OK') { return }
    if (!$reply -or !$reply.StartsWith('OK ')) {
        throw "JMX $($command.Split(' ')[0]) failed for PID $($app.Process.Id)."
    }
    $value = $reply.Substring(3)
    if ($command -eq 'status' -and $app.info.instance -and
        $value.Split(' ')[1] -cne $app.info.instance) {
        throw "JVM identity mismatch for PID $($app.Process.Id)."
    }
    $value
}

function Assert-Route($number, $app, $phase) {
    $notice = Invoke-Local $number '/restart/status' | ConvertFrom-Json
    if ($notice.status.instance -cne $app.info.instance -or $notice.status.phase -cne $phase) {
        throw "Unexpected instance or phase on port $number."
    }
}

function Assert-StandbySupport($jar) {
    # Older releases silently ignore --canai.standby and can start a second writer.
    Add-Type -AssemblyName System.IO.Compression.FileSystem
    $zip = [IO.Compression.ZipFile]::OpenRead($jar)
    try {
        $agent = 'org/tubalabs/canai/app/agent/AgentServiceMBean.class'
        if (!$zip.GetEntry("BOOT-INF/classes/$agent") -and !$zip.GetEntry($agent)) {
            throw 'This release cannot reconnect to managed agent runs.'
        }
        $lifecycle = 'org/tubalabs/canai/app/restart/DeploymentLifecycle.class'
        if (!$zip.GetEntry("BOOT-INF/classes/$lifecycle") -and !$zip.GetEntry($lifecycle)) {
            throw "Cannot prewarm a release without standby support: $jar"
        }
    } finally { $zip.Dispose() }
}

function Invoke-AgentControl($agent, $operation) {
    & $java --add-modules jdk.attach (Join-Path $PSScriptRoot 'StopCanai.java') ([string]$agent.Process.Id) $operation | Out-Host
    if ($operation -eq 'agent-check' -and $LASTEXITCODE -eq 3) {
        if ($Action -eq 'upgrade-agent') { throw 'Replacement agent lacks required execution or MCP support.' }
        return
    }
    if ($LASTEXITCODE) { throw 'Agent service control failed. Check agent.log and agent-errors.log.' }
}

function Assert-RunningAgent($app) {
    $agent = Get-Managed $agentReceipt
    if (!$agent -or $agent.info.protocol -ne 1 -or $agent.Process.Id -ne $app.info.agent) {
        throw 'Agent unavailable or mismatched. Check agent.json and the service logs.'
    }
    Invoke-AgentControl $agent 'agent-check'
}

function Get-AgentService($release) {
    $agent = Get-Managed $agentReceipt
    if ($agent -and $Action -eq 'upgrade-agent') { throw 'Previous agent is still running.' }
    if (!$agent) {
        $arguments = @('--add-modules', 'jdk.attach', '-jar', (Quote-Argument $release.Jar), '--agent-service')
        $process = Start-Process -FilePath $java -ArgumentList $arguments -WorkingDirectory $checkout `
            -WindowStyle Hidden -RedirectStandardOutput (Join-Path $release.Directory 'agent.log') `
            -RedirectStandardError (Join-Path $release.Directory 'agent-errors.log') -PassThru
        try {
            Save-Identity $agentReceipt ([pscustomobject]@{jar=$release.Jar; protocol=1}) $process
            $agent = Get-Managed $agentReceipt
        } finally { $process.Dispose() }
    }
    if ($agent.info.protocol -ne 1) { throw 'Incompatible agent. Drain with -Action upgrade-agent.' }
    Invoke-AgentControl $agent 'agent-check'
    $agent
}

function Stop-AgentService {
    $agent = Get-Managed $agentReceipt
    if ($agent) {
        Invoke-AgentControl $agent 'agent-stop'
        if (!$agent.Process.WaitForExit(30000)) { throw 'Agent service did not exit.' }
    }
    [IO.File]::Delete($agentReceipt)
}

function Start-Standby($release) {
    Assert-StandbySupport $release.Jar
    $agent = Get-AgentService $release
    $number = New-PrivatePort
    $logs = $release.Directory
    $arguments = @('--add-modules', 'jdk.attach', '-jar', (Quote-Argument $release.Jar),
        "--server.port=$number", "--canai.agent.pid=$($agent.Process.Id)",
        '--server.address=127.0.0.1', '--server.forward-headers-strategy=none', '--canai.standby=true',
        "--canai.mcp.public-origin=http://127.0.0.1:$Port",
        '--spring.application.admin.enabled=true', '--spring.jmx.enabled=true',
        (Quote-Argument "--canai.console-log-directory=$logs"))
    if ($managed) {
        $arguments += @((Quote-Argument "--canai.test-deployment.state=$state"),
            "--canai.test-deployment.board=$($managed.board)")
    }
    $process = Start-Process -FilePath $java -ArgumentList $arguments -WorkingDirectory $checkout `
        -WindowStyle Hidden -RedirectStandardOutput (Join-Path $logs 'app.log') `
        -RedirectStandardError (Join-Path $logs 'app-errors.log') -PassThru
    $app = $null
    try {
        $info = [pscustomobject]@{jar=$release.Jar; port=$number; publicPort=$Port; commit=$release.Commit; agent=$agent.Process.Id}
        $info | Add-Member branch $Branch
        $info | Add-Member origin (Get-OriginDigest)
        if ($managed) { $info | Add-Member board $managed.board }
        Save-Identity $pending $info $process
        $app = Get-Managed $pending
        $deadline = [DateTime]::UtcNow.AddMinutes(2)
        while (!$process.WaitForExit(200) -and [DateTime]::UtcNow -lt $deadline) {
            if (!(Test-Port $number)) { continue }
            try { $notice = Invoke-Local $number '/restart/status' | ConvertFrom-Json }
            catch [Net.WebException] { continue }
            if ($notice.status.phase -cne 'RESTARTING') { throw "Unsafe standby at $number." }
            $status = Invoke-Control $app 'status'
            if ($status -like 'STARTING *') { continue }
            if ($status -cne "STANDBY $($notice.status.instance)") { throw 'Standby identity mismatch.' }
            $app.info | Add-Member instance $notice.status.instance
            Write-Receipt $pending $app.info
            Write-Host "Standby ready on port $number (PID $($process.Id))."
            return $app
        }
        throw "Standby not ready. See $logs."
    } catch {
        # No activation command has been issued. This process was launched sealed.
        if (!$process.HasExited) { $process.Kill(); $process.WaitForExit() }
        Disconnect-App $app
        [IO.File]::Delete($pending)
        throw
    } finally { $process.Dispose() }
}

function Stop-App($app) {
    if (!$app -or $app.Process.HasExited) { return }
    try {
        if (!$app.info.publicPort) {
            # A receipt from the previous, single-port launcher.
            & $java --add-modules jdk.attach (Join-Path $state 'StopCanai.java') ([string]$app.Process.Id) | Out-Host
            if ($LASTEXITCODE) { throw 'Legacy drain failed.' }
        } else {
            $phase = (Invoke-Control $app 'status').Split(' ')[0]
            if ($phase -eq 'STARTING') {
                # A previous launcher may have stopped while starting this sealed candidate.
                if ($app.info.instance) { throw 'Unexpected startup state for a deployed JVM.' }
                $app.Process.Kill()
                $app.Process.WaitForExit()
                return
            }
            if ($phase -eq 'ACTIVE') {
                if ($app.info.agent) { Invoke-Control $app 'prepareStop' }
                else { Invoke-Control $app 'prepare' }
                $phase = 'DRAINING'
            }
            if ($phase -eq 'DRAINING') { Invoke-Control $app 'relinquish' }
            if ($phase -ne 'RETIRED') { Invoke-Control $app 'retire' }
            $app.control.StandardInput.WriteLine('shutdown')
        }
        # Spring can spend 30 seconds closing browser streams before Jetty and the JVM exit.
        if (!$app.Process.WaitForExit(45000)) { throw "Canai PID $($app.Process.Id) did not exit." }
    } finally { Disconnect-App $app }
}
