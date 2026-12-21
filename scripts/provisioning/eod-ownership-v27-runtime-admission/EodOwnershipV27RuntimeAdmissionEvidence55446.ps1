function Get-EodOwnershipV27RuntimeAdmissionPins55446 {
    $receipts = [ordered]@{
        'execution.claim.json' = '16B94A1827207EBB077E7C6D2DB64147C9C20A687382ED014A46D09611A7240B'
        'execution/begin.json' = '1BA854BEB199624942C3F52EE8D43E8709DE596C928ABF4A5836052837208932'
        'execution/start-attempt.json' = '913F3DE6F70089039BFF28DC009C2FFD1E508BBC3C61EE483D4A3B0D10C190FB'
        'execution/start-exit.json' = 'BC1C180266B5AD3A3C0D8943FDA418ECC0C93075BA61219705C84A1F8AD26ECD'
        'execution/postmaster.json' = '03FA8D24E742556FD6FB04BA4BA5EABB14B4F9DAD8A7990D075B85B77441B71B'
        'execution/java-attempt.json' = 'D009D65A79D1AF7FD5D0B738D06D68C314C32A0D114601187456D71A31091011'
        'execution/java-exit.json' = 'F943A47EF999D767F59613FE4F6127E734B89FD962B68B79D905FD18677F8572'
        'execution/stop-attempt.json' = '292A5D0832AEE64041CCFDD9426E11C71CF582FB041FE6D273A69A3C29AB00F7'
        'execution/stop-exit.json' = '6E4A9A45D1358546C29DAF387BB934FA857F4F7CC6CF9848A1604DA4A1D67C85'
        'execution/exit.json' = '48808832FDB9E4AA47C2A333277D8E2E519E8B98F1F53F75602ED2C05F8E2908'
        'execution/server.log' = 'C501DB93961FDC27F58D3CB0A728F02B031ED2A9168EFCB08F66D378E9DE0C1B'
    }
    [ordered]@{
        GrantPacketName = 'v27-g2'
        GrantManifestSHA256 = '16C0FA48BDAECE84796241CA7D2F348609C15549E4A4D4E6D5B57F0F9E8C5B79'
        GrantBeginSHA256 = $receipts['execution/begin.json']
        GrantExitSHA256 = $receipts['execution/exit.json']
        StoppedControlSHA256 = 'AD8115915520FDB777DE2EE6E3E180A77FF2DDEDBEB9948B6C8A869868D0D636'
        TargetSystemIdentifier = '7721695678574917308'
        GrantReceiptPins = $receipts
    }
}

function Get-EodOwnershipV27RuntimeAdmissionHbaBytes55446 {
    $lines = @(
        'host postgres eod_ownership_v27_bootstrap 127.0.0.1/32 scram-sha-256'
        'host eod_ownership_v27_baseline eod_ownership_v27_bootstrap 127.0.0.1/32 scram-sha-256'
        'host eod_ownership_v27_baseline eod_ownership_v27_producer 127.0.0.1/32 scram-sha-256'
        'host eod_ownership_v27_baseline eod_ownership_v27_reader 127.0.0.1/32 scram-sha-256'
        'host all all 0.0.0.0/0 reject'
        'host all all ::/0 reject'
    )
    $lf = [string][char]10
    return ,([Text.UTF8Encoding]::new($false, $true).GetBytes(($lines -join $lf) + $lf))
}

function Get-EodOwnershipV27RuntimeAdmissionGrantHelpers55446([string] $TargetRoot) {
    if ($TargetRoot -cnotmatch '^[A-Za-z]:[\\/]' -or [IO.Path]::GetFileName($TargetRoot) -cne 'target') {
        throw 'V27_ADMISSION_TARGET_ROOT'
    }
    $repo = [IO.Path]::GetDirectoryName($TargetRoot)
    $source = Join-Path $repo 'scripts/provisioning/eod-ownership-v27-grants'
    $helpers = [ordered]@{
        'EodOwnershipV27GrantBinding55446.ps1' = '8690B146FBF906D7B15E8C6620DADABB60777C71D1D7326E83DE9E6E012FE678'
        'EodOwnershipV27GrantR2Binding55446.ps1' = 'B9C5725EB12741FB3BCA4AA3C3F475043790D6E1AF7BD5EF9B66950899D00C6E'
    }
    foreach ($name in $helpers.Keys) {
        $path = Join-Path $source $name
        $item = Get-Item -LiteralPath $path -Force -ErrorAction Stop
        if ($item.PSIsContainer) { throw 'V27_ADMISSION_GRANT_HELPER_KIND' }
        while ($item) {
            if ($item.Attributes -band [IO.FileAttributes]::ReparsePoint) { throw 'V27_ADMISSION_GRANT_HELPER_REPARSE' }
            $item = if ($item -is [IO.FileInfo]) { $item.Directory } else { $item.Parent }
        }
        if ((Get-FileHash -LiteralPath $path -Algorithm SHA256 -ErrorAction Stop).Hash -cne $helpers[$name]) {
            throw 'V27_ADMISSION_GRANT_HELPER_HASH'
        }
        $path
    }
}

function Read-EodOwnershipV27RuntimeAdmissionEvidence55446([string] $TargetRoot) {
    foreach ($helper in (Get-EodOwnershipV27RuntimeAdmissionGrantHelpers55446 $TargetRoot)) { . $helper }
    Assert-V27GrantLocal $TargetRoot $true
    $pins = Get-EodOwnershipV27RuntimeAdmissionPins55446
    $grantRoot = Join-Path $TargetRoot $pins.GrantPacketName
    Assert-V27GrantLocal $grantRoot $true
    $manifest = Read-V27GrantJson (Join-Path $grantRoot 'manifest.json') $pins.GrantManifestSHA256
    if ($manifest.Format -cne 'EodOwnershipV27GrantR2OwnerBinding/v1' -or $manifest.PacketName -cne $pins.GrantPacketName -or
        $manifest.Port -ne 55446 -or $manifest.TargetSystemIdentifier -cne $pins.TargetSystemIdentifier -or
        $manifest.Database -cne 'eod_ownership_v27_baseline' -or $manifest.Owner -cne 'eod_ownership_v27_owner' -or
        $manifest.Producer -cne 'eod_ownership_v27_producer' -or $manifest.Reader -cne 'eod_ownership_v27_reader' -or
        $manifest.ProducerDormant -cne $true -or $manifest.ReaderDormant -cne $true -or
        $manifest.StartupAuthorized -cne $false -or $manifest.RoleActivationAuthorized -cne $false) {
        throw 'V27_ADMISSION_GRANT_MANIFEST_SCOPE'
    }
    Assert-EodOwnershipV27GrantManifest55446 $manifest
    $topNames = @($manifest.Files.Keys | Where-Object { $_ -cnotlike 'lib/*' })
    Assert-V27GrantNames @(Get-ChildItem -LiteralPath $grantRoot -Force -Name) (
        $topNames + @('lib', 'manifest.json', 'execution.claim.json', 'execution'))
    $library = Join-Path $grantRoot 'lib'
    Assert-V27GrantLocal $library $true
    $jarNames = @($manifest.Files.Keys | Where-Object { $_ -clike 'lib/*' } | ForEach-Object { Split-Path -Leaf $_ })
    Assert-V27GrantNames @(Get-ChildItem -LiteralPath $library -Force -Name) $jarNames
    foreach ($member in $manifest.Files.Keys) {
        Assert-V27GrantHash (Join-Path $grantRoot $member) $manifest.Files[$member]
    }
    $repo = [IO.Path]::GetDirectoryName($TargetRoot)
    foreach ($name in $manifest.SourceFiles.Keys) {
        Assert-V27GrantHash (Join-Path $repo $name) $manifest.SourceFiles[$name]
    }
    Assert-EodOwnershipV27GrantR2Evidence55446 $TargetRoot $grantRoot $manifest

    $execution = Join-Path $grantRoot 'execution'
    Assert-V27GrantLocal $execution $true
    $executionNames = @($pins.GrantReceiptPins.Keys | Where-Object { $_ -clike 'execution/*' } |
        ForEach-Object { Split-Path -Leaf $_ })
    Assert-V27GrantNames @(Get-ChildItem -LiteralPath $execution -Force -Name) $executionNames
    $receipts = @{}
    foreach ($name in $pins.GrantReceiptPins.Keys) {
        $path = Join-Path $grantRoot $name
        if ($name -ceq 'execution/server.log') {
            Assert-V27GrantHash $path $pins.GrantReceiptPins[$name]
            continue
        }
        $record = Read-V27GrantJson $path $pins.GrantReceiptPins[$name]
        if ($record.Format -cne 'EodOwnershipV27GrantR2NativeReceipt/v1' -or $record.Kind -cne (Split-Path -Leaf $name) -or
            $record.ManifestSHA256 -cne $pins.GrantManifestSHA256 -or $record.Port -ne 55446 -or
            $record.SystemIdentifier -cne $pins.TargetSystemIdentifier -or $record.LauncherPID -le 0 -or
            $record.BaselineManifestSHA256 -cne $manifest.BaselineManifestSHA256 -or
            $record.PriorOwnerManifestSHA256 -cne $manifest.BaselineOwnerManifestSHA256 -or
            $record.PriorBeginSHA256 -cne $manifest.PriorBeginSHA256 -or $record.PriorExitSHA256 -cne $manifest.PriorExitSHA256 -or
            $record.OriginalGrantPacketName -cne $manifest.OriginalGrantPacketName -or
            $record.OriginalGrantManifestSHA256 -cne $manifest.OriginalGrantManifestSHA256 -or
            $record.NoMatchEvidenceSHA256 -cne $manifest.NoMatchEvidenceSHA256) {
            throw 'V27_ADMISSION_GRANT_RECEIPT_SCOPE'
        }
        $receipts[$name] = $record
    }
    $claim = $receipts['execution.claim.json'].Detail
    $begin = $receipts['execution/begin.json']
    $postmaster = $receipts['execution/postmaster.json'].Detail
    $exit = $receipts['execution/exit.json'].Detail
    if ($claim.StartupBudget -ne 1 -or $claim.JavaBudget -ne 1 -or $claim.ShutdownBudget -ne 1 -or
        @($receipts.Values | Where-Object LauncherPID -ne $begin.LauncherPID).Count -or !$begin.Detail.FirstAttempt -or
        $begin.Detail.ControlBeforeSHA256 -cne $manifest.StoppedControlSHA256 -or
        !$postmaster.OnlyLoopback -or $postmaster.PID -ne $exit.PostmasterPID -or $postmaster.PID -le 0 -or
        $postmaster.Session -le 0 -or $exit.Outcome -cne 'GRANTS_VERIFIED_CLEAN_STOP' -or $exit.FailureStage -or
        !$exit.CleanStop -or !$exit.ProtectedPreserved -or !$exit.ConfigurationPreserved -or $exit.CleanupFailed -or
        $exit.ControlBeforeSHA256 -cne $manifest.StoppedControlSHA256 -or
        $exit.ControlAfterSHA256 -cne $pins.StoppedControlSHA256) {
        throw 'V27_ADMISSION_GRANT_CYCLE_SCOPE'
    }
    Assert-V27GrantNames @($begin.Detail.ConfigurationSHA256.Keys) @($manifest.StoppedConfigFiles.Keys)
    foreach ($name in $manifest.StoppedConfigFiles.Keys) {
        if ($begin.Detail.ConfigurationSHA256[$name] -cne $manifest.StoppedConfigFiles[$name]) {
            throw 'V27_ADMISSION_GRANT_CONFIG_PIN'
        }
    }
    foreach ($phase in @('Start', 'Java', 'Stop')) {
        $name = $phase.ToLowerInvariant()
        $attemptName = "execution/$name-attempt.json"
        $exitName = "execution/$name-exit.json"
        $attempt = $receipts[$attemptName].Detail
        $native = $exit[$phase]
        $child = $receipts[$exitName].Detail
        if ($attempt.AttemptBudget -ne 1 -or !$attempt.InheritedConsole -or
            $native.Calls -ne 1 -or !$native.ExitObserved -or $native.TimedOut -or $native.ExitCode -ne 0 -or
            $native.AttemptSHA256 -cne $pins.GrantReceiptPins[$attemptName] -or
            $native.ExitSHA256 -cne $pins.GrantReceiptPins[$exitName] -or
            $child.Calls -ne 1 -or !$child.ExitObserved -or $child.TimedOut -or $child.ExitCode -ne 0 -or
            $child.PID -ne $native.PID -or $child.PID -le 0 -or $child.AttemptSHA256 -cne $native.AttemptSHA256) {
            throw 'V27_ADMISSION_GRANT_NATIVE_CHAIN'
        }
    }
    $baseline = Read-EodOwnershipV27GrantBaseline55446 $TargetRoot
    Assert-EodOwnershipV27GrantProtected55446 $TargetRoot $baseline.OwnerManifest
    return @{
        Pins = $pins
        GrantManifest = $manifest
        GrantRoot = $grantRoot
        Baseline = $baseline
        GrantReceipts = $receipts
        Paths = Get-EodOwnershipV27GrantPaths55446 $TargetRoot
    }
}

function Assert-EodOwnershipV27RuntimeAdmissionStopped55446([string] $TargetRoot,
    [System.Collections.IDictionary] $Evidence, [bool] $RuntimeHbaInstalled = $false) {
    foreach ($helper in (Get-EodOwnershipV27RuntimeAdmissionGrantHelpers55446 $TargetRoot)) { . $helper }
    $paths = Get-EodOwnershipV27GrantPaths55446 $TargetRoot
    if ($Evidence.Paths.Data -cne $paths.Data -or $Evidence.Paths.Bin -cne $paths.Bin) {
        throw 'V27_ADMISSION_STOPPED_TARGET_PATH'
    }
    $grantBinding = Get-EodOwnershipV27GrantBinding55446
    foreach ($name in $grantBinding.StoppedConfigFiles.Keys) {
        $expected = $grantBinding.StoppedConfigFiles[$name]
        if ($RuntimeHbaInstalled -and $name -ceq 'pg_hba.conf') {
            $expected = [Convert]::ToHexString([Security.Cryptography.SHA256]::HashData(
                (Get-EodOwnershipV27RuntimeAdmissionHbaBytes55446)))
        }
        Assert-V27GrantHash (Join-Path $paths.Data $name) $expected
    }
    foreach ($name in @('postmaster.pid', 'recovery.signal', 'standby.signal')) {
        if (Test-Path -LiteralPath (Join-Path $paths.Data $name)) { throw 'V27_ADMISSION_TARGET_STOPPED_STATE' }
    }
    $listeners = @(Get-NetTCPConnection -State Listen -ErrorAction Stop | Where-Object LocalPort -eq 55446)
    $processes = @(Get-CimInstance Win32_Process -Filter "Name='postgres.exe'" -OperationTimeoutSec 5 -ErrorAction Stop |
        Where-Object { $_.CommandLine -and
            $_.CommandLine.Replace('/', '\').Contains($paths.Data, [StringComparison]::OrdinalIgnoreCase) })
    if ($listeners.Count -or $processes.Count) { throw 'V27_ADMISSION_TARGET_STOPPED_STATE' }

    $pins = Get-EodOwnershipV27RuntimeAdmissionPins55446
    $control = Join-Path $paths.Bin 'pg_controldata.exe'
    Assert-V27GrantHash $control $Evidence.Baseline.Manifest.nativeExecutables['pg_controldata.exe']
    Assert-V27GrantHash (Join-Path $paths.Data 'global/pg_control') $pins.StoppedControlSHA256
    $rows = @(& $control $paths.Data 2>$null)
    if ($LASTEXITCODE -ne 0) { throw 'V27_ADMISSION_CONTROL_UNAVAILABLE' }
    foreach ($pattern in @("^Database system identifier:\s+$($pins.TargetSystemIdentifier)\s*$",
        '^Database cluster state:\s+shut down\s*$', '^Catalog version number:\s+202506291\s*$',
        '^Data page checksum version:\s+1\s*$')) {
        if (@($rows | Where-Object { $_ -cmatch $pattern }).Count -ne 1) {
            throw 'V27_ADMISSION_CONTROL_IDENTITY'
        }
    }
}
