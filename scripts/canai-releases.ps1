# Build-Release creates one directory per build, even for repeated deployments of one commit.
$releaseDirectoryPattern = '\A[0-9a-f]{40}([0-9a-f]{24})?-[0-9a-f]{32}\z'
$releaseJarPattern = '\ACanai-[0-9]+(\.[0-9]+)+(-SNAPSHOT)?\.jar\z'

function Get-LiveRelease($root, $info) {
    if ($info.jar -isnot [string]) { throw 'Missing release path.' }
    $jar = [IO.FileInfo]::new($info.jar)
    $directory = $jar.Directory
    if (!$jar.Exists -or $jar.FullName -ne $info.jar -or $jar.Name -cnotmatch $releaseJarPattern -or
        $directory.Parent.FullName -ne $root.FullName -or $directory.Name -cnotmatch $releaseDirectoryPattern -or
        ($directory.Attributes -band [IO.FileAttributes]::ReparsePoint) -or
        ($jar.Attributes -band [IO.FileAttributes]::ReparsePoint)) {
        throw 'Unexpected or inaccessible live release.'
    }
    $jar
}

function Get-ProtectedReleases($root) {
    if ((Test-Path -LiteralPath $pending) -or (Test-Path -LiteralPath $retiring)) {
        throw 'Handover has not finished.'
    }
    # An interrupted upgrade can be between stopping the old JVMs and saving the new receipts.
    $upgrade = Join-Path $state 'upgrade.json'
    if (Test-Path -LiteralPath $upgrade) {
        $result = Get-Content -LiteralPath $upgrade -Raw -Encoding UTF8 | ConvertFrom-Json
        if ($result.phase -cne 'verified') { throw 'Agent upgrade has not been verified.' }
    }
    $running = Get-Managed $receipt
    $agent = Get-Managed $agentReceipt
    $proxy = Get-Managed $proxyReceipt 'caddy'
    if (!$running -or !$agent -or !$proxy -or !$running.info.instance -or !$running.info.completed -or
        $running.info.publicPort -ne $Port -or $proxy.port -ne $Port -or
        $running.info.agent -ne $agent.Process.Id -or $agent.info.protocol -ne 1) {
        throw 'Cannot confirm the running installation.'
    }
    $application = Get-LiveRelease $root $running.info
    if ($application.Directory.Name.Split('-')[0] -cne $running.info.commit) {
        throw 'Running commit mismatch.'
    }
    Assert-Route $Port $running 'NORMAL'
    $application
    Get-LiveRelease $root $agent.info
}

function Remove-ObsoleteReleaseJars {
    try {
        $root = [IO.DirectoryInfo]::new((Join-Path $state 'releases'))
        if ($root.Attributes -band [IO.FileAttributes]::ReparsePoint) {
            throw 'Unexpected link at the release directory.'
        }
        $protected = @(Get-ProtectedReleases $root)
        # Only names from a live release or the original launcher. Never glob for *.jar.
        $names = $protected.Name + @('Canai-1.0-SNAPSHOT.jar')
        foreach ($directory in $root.GetDirectories()) {
            if ($directory.Name -cnotmatch $releaseDirectoryPattern -or
                $directory.FullName -in $protected.DirectoryName -or
                ($directory.Attributes -band [IO.FileAttributes]::ReparsePoint)) { continue }
            try {
                foreach ($jar in $directory.GetFiles()) {
                    if ($jar.Name -cnotin $names -or
                        ($jar.Attributes -band [IO.FileAttributes]::ReparsePoint)) { continue }
                    $jar.Delete()
                }
            } catch {
                Write-Warning "Cannot clean release $($directory.Name). Will retry later. $($_.Exception.Message)"
            }
        }
    } catch {
        Write-Warning "Release cleanup deferred. $($_.Exception.Message)"
    }
}
