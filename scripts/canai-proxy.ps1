function Get-Digest($stream) {
    $algorithm = [Security.Cryptography.SHA256]::Create()
    try { [BitConverter]::ToString($algorithm.ComputeHash($stream)).Replace('-', '') }
    finally { $algorithm.Dispose(); $stream.Dispose() }
}

# Pinned GitHub release assets. Check the archive and the installed executable before use.
function Install-Caddy {
    $architecture = if ($env:PROCESSOR_ARCHITEW6432) { $env:PROCESSOR_ARCHITEW6432 } else { $env:PROCESSOR_ARCHITECTURE }
    $hash = switch ($architecture) {
        'AMD64' { 'ad93112d335ee687100c4c9f11bced16ca590377976b7fe7883882b9e797e472' }
        'ARM64' { 'bdf5fa34e7f3646ee04f59634d66cbcbfa39516f08108d8661ff3ceb3913a0c7' }
        default { throw "Unsupported architecture $architecture." }
    }
    $name = "caddy_2.11.9_windows_$($architecture.ToLowerInvariant()).zip"
    $archive = Join-Path $state $name
    if (!(Test-Path -LiteralPath $archive)) {
        $download = "$archive.$([guid]::NewGuid()).tmp"
        try {
            $ProgressPreference = 'SilentlyContinue'
            Invoke-WebRequest -UseBasicParsing -Uri "https://github.com/caddyserver/caddy/releases/download/v2.11.9/$name" -OutFile $download
            if ((Get-Digest ([IO.File]::OpenRead($download))) -ne $hash) { throw 'Invalid Caddy download digest.' }
            [IO.File]::Move($download, $archive)
        } finally { [IO.File]::Delete($download) }
    }
    if ((Get-Digest ([IO.File]::OpenRead($archive))) -ne $hash) { throw 'Invalid cached Caddy archive.' }
    Add-Type -AssemblyName System.IO.Compression.FileSystem
    $zip = [IO.Compression.ZipFile]::OpenRead($archive)
    try {
        $entry = $zip.GetEntry('caddy.exe')
        if (!(Test-Path -LiteralPath $caddy)) {
            [IO.Compression.ZipFileExtensions]::ExtractToFile($entry, $caddy)
        }
        $expected = Get-Digest $entry.Open()
        if ((Get-Digest ([IO.File]::OpenRead($caddy))) -ne $expected) { throw 'Invalid Caddy executable.' }
    } finally { $zip.Dispose() }
}

function New-Configuration($proxy, $upstream) {
    $target = "127.0.0.1:$upstream"
    $forward = @('X-Forwarded-For','X-Forwarded-Host','X-Forwarded-Proto')
    $invalid = foreach ($name in ($forward + 'Forwarded')) { @{header=@{$name=@()}} }
    # The listener is loopback-only. Normalize only matching local Host/Origin pairs.
    $local = foreach ($address in '127.0.0.1','localhost','[::1]') {
        $authority = "$($address):$($proxy.port)"
        foreach ($origin in @($null, "http://$authority")) {
            $headers = @{Host=@($authority); Origin=$null}
            if ($origin) { $headers.Origin = @($origin) }
            @{path=@('/mcp/boards/*'); header=$headers}
        }
    }
    $mcp = @{handler='reverse_proxy'; upstreams=@(@{dial=$target})
        headers=@{request=@{set=@{Host=@($target)}; delete=($forward + 'Origin')}}}
    $browser = @{handler='reverse_proxy'; upstreams=@(@{dial=$target}); flush_interval=-1}
    $routes = @(
        @{match=@($invalid); handle=@(@{handler='static_response'; status_code=401}); terminal=$true}
        @{match=@($local); handle=@($mcp); terminal=$true}
        @{match=@(@{path=@('/mcp/boards/*')})
            handle=@(@{handler='static_response'; status_code=401}); terminal=$true}
        @{handle=@($browser)}
    )
    $server = @{listen=@("127.0.0.1:$($proxy.port)"); routes=$routes; automatic_https=@{disable=$true}}
    @{admin=@{listen="127.0.0.1:$($proxy.admin)"; config=@{persist=$false}}
        apps=@{http=@{servers=@{$proxy.key=$server}}}} | ConvertTo-Json -Depth 20 -Compress
}

function Invoke-Local($number, $path, $body = $null) {
    $request = [Net.HttpWebRequest]::Create("http://127.0.0.1:$number$path")
    $request.Proxy = $null
    $request.KeepAlive = $false
    $request.Timeout = 5000
    $request.ReadWriteTimeout = 5000
    $request.AllowAutoRedirect = $false
    $request.ServicePoint.Expect100Continue = $false
    if ($null -ne $body) {
        $request.Method = 'POST'
        $request.ContentType = 'application/json'
        $bytes = [Text.Encoding]::UTF8.GetBytes($body)
        $request.ContentLength = $bytes.Length
        $stream = $request.GetRequestStream()
        try { $stream.Write($bytes, 0, $bytes.Length) } finally { $stream.Dispose() }
    }
    $response = $request.GetResponse()
    try {
        if ([int]$response.StatusCode -ne 200) { throw "Unexpected HTTP status for $path." }
        $reader = [IO.StreamReader]::new($response.GetResponseStream())
        try { $reader.ReadToEnd() } finally { $reader.Dispose() }
    } finally { $response.Dispose() }
}

function Get-ProxyConfiguration($proxy) {
    if ($proxy.Process.HasExited) { throw 'Caddy exited.' }
    $json = Invoke-Local $proxy.admin '/config/'
    $config = $json | ConvertFrom-Json
    if ($config.admin.listen -ne "127.0.0.1:$($proxy.admin)" -or
        $config.apps.http.servers.($proxy.info.key).listen[0] -ne "127.0.0.1:$($proxy.port)") {
        throw 'Caddy administration endpoint does not match its receipt.'
    }
    $json
}

function Set-Route($proxy, $config) {
    if ($proxy.Process.HasExited) { throw 'Caddy exited.' }
    $null = Invoke-Local $proxy.admin '/load' $config
}

function Start-Proxy($upstream) {
    Install-Caddy
    $info = [pscustomobject]@{port=$Port; admin=(New-PrivatePort); exe=$caddy; key="canai-$([guid]::NewGuid())"}
    $config = Join-Path $state 'caddy.json'
    [IO.File]::WriteAllText($config, (New-Configuration $info $upstream))
    $logs = Join-Path $state "proxy-$([guid]::NewGuid())"
    $process = Start-Process -FilePath $caddy -ArgumentList @('run','--config',(Quote-Argument $config)) `
        -WorkingDirectory $state -WindowStyle Hidden -RedirectStandardOutput "$logs.log" `
        -RedirectStandardError "$logs.err" -PassThru
    try {
        Save-Identity $proxyReceipt $info $process
        $deadline = [DateTime]::UtcNow.AddSeconds(25)
        while (!$process.WaitForExit(100) -and [DateTime]::UtcNow -lt $deadline) {
            if (Test-Port $info.admin) {
                $proxy = Get-Managed $proxyReceipt 'caddy'
                $null = Get-ProxyConfiguration $proxy
                return $proxy
            }
        }
        throw "Caddy failed to start. See $logs.err."
    } catch {
        if (!$process.HasExited) { $process.Kill(); $process.WaitForExit() }
        [IO.File]::Delete($proxyReceipt)
        throw
    } finally { $process.Dispose() }
}

function Stop-Proxy($proxy) {
    if ($proxy -and !$proxy.Process.HasExited) {
        $null = Get-ProxyConfiguration $proxy
        $null = Invoke-Local $proxy.admin '/stop' ''
        if (!$proxy.Process.WaitForExit(30000)) { throw 'Caddy did not shut down.' }
    }
    [IO.File]::Delete($proxyReceipt)
}
