function Assert-V27GrantLocal([string] $Path, [bool] $Directory = $false) {
    if ($Path -cnotmatch '^[A-Za-z]:[\\/]') { throw 'LOCAL_PATH_REQUIRED' }
    $item = Get-Item -LiteralPath $Path -Force
    if ($item.PSIsContainer -ne $Directory) { throw 'PATH_KIND' }
    while ($item) {
        if ($item.Attributes -band [IO.FileAttributes]::ReparsePoint) { throw 'REPARSE_PATH' }
        $item = if ($item -is [IO.FileInfo]) { $item.Directory } else { $item.Parent }
    }
}

function Assert-V27GrantHash([string] $Path, [string] $Hash) {
    Assert-V27GrantLocal $Path
    if ($Hash -cnotmatch '^[A-F0-9]{64}$' -or (Get-FileHash -LiteralPath $Path).Hash -cne $Hash) {
        throw 'HASH_MISMATCH'
    }
}

function Assert-V27GrantNames([string[]] $Actual, [string[]] $Expected) {
    if ($Actual.Count -ne $Expected.Count -or @(Compare-Object -CaseSensitive $Expected $Actual).Count) {
        throw 'EXACT_INVENTORY_MISMATCH'
    }
}

function Read-V27GrantJson([string] $Path, [string] $Hash) {
    Assert-V27GrantLocal $Path
    $bytes = [IO.File]::ReadAllBytes($Path)
    if ([Convert]::ToHexString([Security.Cryptography.SHA256]::HashData($bytes)) -cne $Hash) { throw 'JSON_HASH_MISMATCH' }
    return [Text.UTF8Encoding]::new($false, $true).GetString($bytes) | ConvertFrom-Json -AsHashtable -Depth 20
}

function Get-EodOwnershipV27GrantBinding55446 {
    [ordered]@{
        BaselinePacketName = 'eod-ownership-v27-baseline-packet-55446-v1'
        BaselineOwnerPacketName = 'eod-ownership-v27-baseline-owner-55446-v1'
        BaselineManifestSHA256 = '36C4379B7B61DE8F0B1526A262A44F41DA71A823C4F49FE80210F8DDF2AB3FC3'
        BaselineOwnerManifestSHA256 = 'E206F93CFAB5F3736153C234015CAFD14C5DE783D8ABE357812E9F5A8DFADF01'
        PriorBeginSHA256 = 'C5D5348E0110D04065B4675CC4197CD816D707980DE28947EE2123248C6B0CC3'
        PriorExitSHA256 = '230DF027E5AA4F5BD39601F18DAAE446585E002055B771CA9DB943FB170D160D'
        ReadbackSQLSHA256 = '627F287000329E59A43151503323DC8A6AAE621305A9F1437E87028EB162E67E'
        TargetSystemIdentifier = '7721695678574917308'
        StoppedControlSHA256 = '9555F1F81B86F18165D67A860CE5A85254B0549A8ED3FD066A0739F34FAF3E17'
        StoppedConfigFiles = [ordered]@{
            'PG_VERSION' = '7EE29791FC17E986B97128845622B077FB45E349FDB80523FAC9DBA879B4AD60'
            'postgresql.conf' = '5CCCCF32E81B4A73CD5B6710C82D34743DA1D7E0A97C02825A88BB507C598D72'
            'postgresql.auto.conf' = 'EF0843FCE52217A6815D36E76A88F618494C851EFC3EB9E1A794FE0D8DCCDD81'
            'pg_hba.conf' = '0F1665FF68B9156AA90466974C03FC8C458FF8BD122488889EC89438C8DA9CF5'
            'pg_ident.conf' = 'E3B0C44298FC1C149AFBF4C8996FB92427AE41E4649B934CA495991B7852B855'
        }
        Receipts = [ordered]@{
            'execution.claim.json' = '5817C97A66F782AA0D760FFB47B43433D3D3E010DD65447FD51F7986E481C499'
            'execution/begin.json' = 'C5D5348E0110D04065B4675CC4197CD816D707980DE28947EE2123248C6B0CC3'
            'execution/initdb-attempt.json' = 'C3EA7352849DE57F4169FC8F1A9D7A3F4DB4CCE72D0A29718306A32F1357A8ED'
            'execution/initdb-exit.json' = '7A7CC02301444B20E9CF450D267E81C02947FCB9A333F4B2E58EB0D87FACC502'
            'execution/initialized.json' = '04A9217C9963C5B1D13907748CAE93B0627BAB8575CDA8FD050CA7112E9C7EDB'
            'execution/start-attempt.json' = '9C3A4FBBD7F6A8DDD68217D156D66D48F10D7F3BE5666AD94F3224A49CD605EA'
            'execution/start-exit.json' = '7B28E42F6C17E8225B878F4E99B4D2EAF022F06A9C9171DAE4420BD29962F39D'
            'execution/postmaster.json' = '18F70A65EE9140A7BF39015F87E050D21AA61428D7E62DB343CC7C0541D29140'
            'execution/java-attempt.json' = 'BAFEE0250C9FA917DE0FBF3B55D2559E8E501A31F723FDB5A76EDBF4B04A8F2E'
            'execution/java-exit.json' = 'A946B39A0D06ABF559F98DE21FAA4AB4200B483403F56643AF8EA98E0C0A4073'
            'execution/stop-attempt.json' = 'E14A7157B08ACFB4DFF1C40C10CA6278A8EBD490B2B51091CA07EA50BF80A95E'
            'execution/stop-exit.json' = '4D0299F35C50A669AC434829708D06B8EB20CC1D5CED2B62693B13FE9A1844E2'
            'execution/exit.json' = '230DF027E5AA4F5BD39601F18DAAE446585E002055B771CA9DB943FB170D160D'
            'execution/server.log' = 'EAD33E0DB279F2042BA62913E51D2D3B80353EB1E0B795FB64FF437D2B042262'
        }
    }
}

function Get-EodOwnershipV27GrantPaths55446([string] $TargetRoot) {
    $binding = Get-EodOwnershipV27GrantBinding55446
    [pscustomobject]@{
        Baseline = Join-Path $TargetRoot $binding.BaselinePacketName
        BaselineOwner = Join-Path $TargetRoot $binding.BaselineOwnerPacketName
        Data = Join-Path ([Environment]::GetFolderPath('LocalApplicationData')) 'KiteEodOwnershipV27Baseline-01/data'
        Bin = Join-Path ([Environment]::GetFolderPath('ProgramFiles')) 'PostgreSQL/18/bin'
        Provisioner = 'apps/trading-core/src/main/java/com/kitehybrid/platform/operator/infrastructure/PostgresEodOwnershipGrantProvisioner.java'
    }
}

function Assert-EodOwnershipV27GrantManifest55446([System.Collections.IDictionary] $Manifest) {
    $binding = Get-EodOwnershipV27GrantBinding55446
    foreach ($key in @('BaselinePacketName','BaselineOwnerPacketName','BaselineManifestSHA256','BaselineOwnerManifestSHA256',
            'PriorBeginSHA256','PriorExitSHA256','ReadbackSQLSHA256','TargetSystemIdentifier','StoppedControlSHA256')) {
        if ($Manifest[$key] -cne $binding[$key]) { throw 'BOUND_BASELINE_SCOPE' }
    }
    foreach ($entry in @(@{Name='StoppedConfigFiles'; Pins=$binding.StoppedConfigFiles},
            @{Name='BaselineReceiptPins'; Pins=$binding.Receipts})) {
        $pins = $Manifest[$entry.Name]
        Assert-V27GrantNames @($pins.Keys) @($entry.Pins.Keys)
        foreach ($name in $entry.Pins.Keys) {
            if ($pins[$name] -cne $entry.Pins[$name]) { throw 'BOUND_BASELINE_PIN_SCOPE' }
        }
    }
}

function Read-EodOwnershipV27GrantBaseline55446([string] $TargetRoot) {
    $binding = Get-EodOwnershipV27GrantBinding55446
    $paths = Get-EodOwnershipV27GrantPaths55446 $TargetRoot
    $baseline = Read-V27GrantJson (Join-Path $paths.Baseline 'manifest.json') $binding.BaselineManifestSHA256
    $owner = Read-V27GrantJson (Join-Path $paths.BaselineOwner 'manifest.json') $binding.BaselineOwnerManifestSHA256
    $target = Read-V27GrantJson (Join-Path $paths.Baseline 'target.json') $baseline.files['target.json']
    if ($baseline.format -cne 'EodOwnershipV27BaselineManifest/v1' -or
        $owner.Format -cne 'EodOwnershipV27BaselineOwnerBinding/v1' -or
        $owner.BaselineManifestSHA256 -cne $binding.BaselineManifestSHA256 -or
        $owner.BaselinePacketName -cne $binding.BaselinePacketName -or
        $target.host -cne '127.0.0.1' -or $target.port -ne 55446 -or
        $target.database -cne 'eod_ownership_v27_baseline' -or $target.administrator -cne 'eod_ownership_v27_bootstrap' -or
        $target.owner -cne 'eod_ownership_v27_owner' -or $target.producer -cne 'eod_ownership_v27_producer' -or
        $target.reader -cne 'eod_ownership_v27_reader' -or !$target.runtimeInitiallyNoLogin -or
        $target.runtimeInitialDatabasePrivilege -cne 'CONNECT' -or @($target.runtimeInitialSchemaOrObjectPrivileges).Count -or
        !$target.defaultTransactionReadOnly -or $target.dataDirectory.Replace('/', '\') -ine $paths.Data -or
        $target.postgresBinDirectory.Replace('/', '\') -ine $paths.Bin -or
        ($target.migrationVersions -join ',') -cne '1,2,3,4,5,6,7,8,9,10,27') { throw 'V27_GRANT_BASELINE_SCOPE' }
    foreach ($name in $baseline.files.Keys) { Assert-V27GrantHash (Join-Path $paths.Baseline $name) $baseline.files[$name] }
    foreach ($name in $owner.Files.Keys) { Assert-V27GrantHash (Join-Path $paths.BaselineOwner $name) $owner.Files[$name] }
    Assert-V27GrantHash (Join-Path $paths.Baseline 'verify-baseline.sql') $binding.ReadbackSQLSHA256
    foreach ($name in $baseline.nativeExecutables.Keys) {
        Assert-V27GrantHash (Join-Path $paths.Bin $name) $baseline.nativeExecutables[$name]
    }

    $execution = Join-Path $paths.BaselineOwner 'execution'
    Assert-V27GrantLocal $execution $true
    $names = @($binding.Receipts.Keys | Where-Object { $_ -clike 'execution/*' } | ForEach-Object { Split-Path -Leaf $_ })
    Assert-V27GrantNames @(Get-ChildItem -LiteralPath $execution -Force -Name) $names
    $receipts = @{}
    foreach ($entry in $binding.Receipts.GetEnumerator()) {
        $file = Join-Path $paths.BaselineOwner $entry.Key
        if ($entry.Key -cnotlike '*.json') {
            Assert-V27GrantHash $file $entry.Value
            continue
        }
        $record = Read-V27GrantJson $file $entry.Value
        $leaf = Split-Path -Leaf $entry.Key
        if ($record.Format -cne 'EodOwnershipV27BaselineNativeReceipt/v1' -or $record.Kind -cne $leaf -or
            $record.ManifestSHA256 -cne $binding.BaselineOwnerManifestSHA256 -or
            $record.BaselineManifestSHA256 -cne $binding.BaselineManifestSHA256 -or $record.Port -ne 55446) {
            throw 'V27_GRANT_PRIOR_RECEIPT_SCOPE'
        }
        $receipts[$leaf] = $record
    }
    $exit = $receipts['exit.json']
    $begin = $receipts['begin.json']
    $claim = $receipts['execution.claim.json']
    $initialized = $receipts['initialized.json']
    $postmaster = $receipts['postmaster.json']
    if ($exit.Detail.Outcome -cne 'BASELINE_VERIFIED_CLEAN_STOP' -or !$exit.Detail.CleanStop -or
        !$exit.Detail.ProtectedPreserved -or $exit.Detail.CleanupFailed -or $exit.Detail.FailureStage -or
        $exit.SystemIdentifier -cne $binding.TargetSystemIdentifier -or
        @($receipts.Values | Where-Object LauncherPID -ne $exit.LauncherPID).Count -or
        $claim.Detail.InitBudget -ne 1 -or $claim.Detail.StartupBudget -ne 1 -or
        $claim.Detail.JavaBudget -ne 1 -or $claim.Detail.ShutdownBudget -ne 1 -or
        !$begin.Detail.FirstAttempt -or !$begin.Detail.FreshPrivateRoot -or
        !$postmaster.Detail.OnlyLoopback -or $postmaster.Detail.PID -ne $exit.Detail.PostmasterPID -or
        $initialized.Detail.ControlledState -cne 'shut down' -or $initialized.Detail.Checksums -ne 1 -or
        $initialized.Detail.HbaSHA256 -cne $binding.StoppedConfigFiles['pg_hba.conf'] -or
        $initialized.Detail.IdentSHA256 -cne $binding.StoppedConfigFiles['pg_ident.conf']) { throw 'V27_GRANT_PRIOR_EXIT' }
    foreach ($name in $receipts.Keys) {
        $beforeInit = $name -in @('execution.claim.json','begin.json','initdb-attempt.json','initdb-exit.json')
        if (($beforeInit -and $receipts[$name].SystemIdentifier) -or
            (!$beforeInit -and $receipts[$name].SystemIdentifier -cne $binding.TargetSystemIdentifier)) {
            throw 'V27_GRANT_PRIOR_RECEIPT_IDENTITY'
        }
    }
    foreach ($phase in @('Initdb','Start','Java','Stop')) {
        $native = $exit.Detail[$phase]
        $name = $phase.ToLowerInvariant()
        $attempt = $receipts["$name-attempt.json"].Detail
        $child = $receipts["$name-exit.json"].Detail
        if ($attempt.AttemptBudget -ne 1 -or !$attempt.InheritedConsole -or
            $native.Calls -ne 1 -or !$native.ExitObserved -or $native.TimedOut -or $native.ExitCode -ne 0 -or
            $native.AttemptSHA256 -cne $binding.Receipts["execution/$name-attempt.json"] -or
            $native.ExitSHA256 -cne $binding.Receipts["execution/$name-exit.json"] -or
            $child.Calls -ne 1 -or !$child.ExitObserved -or $child.TimedOut -or $child.ExitCode -ne 0 -or
            $child.PID -ne $native.PID -or $child.AttemptSHA256 -cne $native.AttemptSHA256) {
            throw 'V27_GRANT_PRIOR_NATIVE_CHAIN'
        }
    }
    return @{ Manifest = $baseline; OwnerManifest = $owner; Target = $target }
}

function Assert-EodOwnershipV27GrantProtected55446([string] $TargetRoot, [System.Collections.IDictionary] $BaselineOwnerManifest) {
    $repo = [IO.Path]::GetDirectoryName($TargetRoot)
    $checker = 'scripts/provisioning/Prepare-EodOwnershipV27BaselineOwner55446.ps1'
    $protectionSource = 'scripts/provisioning/Prepare-ProtectiveV25BaselineOwner55445.ps1'
    foreach ($name in @($checker, $protectionSource)) {
        Assert-V27GrantHash (Join-Path $repo $name) $BaselineOwnerManifest.SourceFiles[$name]
    }
    $actual = & (Join-Path $repo $checker) -Mode VerifyProtection | ConvertFrom-Json -AsHashtable
    $expected = $BaselineOwnerManifest.ProtectedBoundary
    Assert-V27GrantNames @($actual.Keys) @($expected.Keys)
    foreach ($key in $expected.Keys) {
        if ($actual[$key] -cne $expected[$key]) { throw 'V27_GRANT_PROTECTED_BOUNDARY_CHANGED' }
    }
    if ($actual.StoppedClustersVerified -ne 2 -or $actual.PriorEvidenceVerified -ne 9) {
        throw 'V27_GRANT_PROTECTED_BOUNDARY_SCOPE'
    }
}

function Assert-EodOwnershipV27GrantStopped55446([string] $TargetRoot, [System.Collections.IDictionary] $BaselineManifest) {
    $binding = Get-EodOwnershipV27GrantBinding55446
    $paths = Get-EodOwnershipV27GrantPaths55446 $TargetRoot
    foreach ($name in $binding.StoppedConfigFiles.Keys) {
        Assert-V27GrantHash (Join-Path $paths.Data $name) $binding.StoppedConfigFiles[$name]
    }
    foreach ($name in @('recovery.signal','standby.signal')) {
        if (Test-Path -LiteralPath (Join-Path $paths.Data $name)) { throw 'V27_GRANT_RECOVERY_SIGNAL' }
    }
    $control = Join-Path $paths.Bin 'pg_controldata.exe'
    Assert-V27GrantHash $control $BaselineManifest.nativeExecutables['pg_controldata.exe']
    $listeners = @(Get-NetTCPConnection -State Listen | Where-Object LocalPort -eq 55446)
    $processes = @(Get-CimInstance Win32_Process -Filter "Name='postgres.exe'" -OperationTimeoutSec 5 |
        Where-Object { $_.CommandLine -and
            $_.CommandLine.Replace('/', '\').Contains($paths.Data, [StringComparison]::OrdinalIgnoreCase) })
    if ((Test-Path -LiteralPath (Join-Path $paths.Data 'postmaster.pid')) -or $listeners.Count -or $processes.Count) {
        throw 'STOPPED_TARGET_ACTIVE'
    }
    Assert-V27GrantHash (Join-Path $paths.Data 'global/pg_control') $binding.StoppedControlSHA256
    $rows = @(& $control $paths.Data 2>$null)
    if ($LASTEXITCODE -ne 0) { throw 'CONTROL_UNAVAILABLE' }
    foreach ($pattern in @("^Database system identifier:\s+$($binding.TargetSystemIdentifier)\s*$",
        '^Database cluster state:\s+shut down\s*$', '^Catalog version number:\s+202506291\s*$',
        '^Data page checksum version:\s+1\s*$')) {
        if (@($rows | Where-Object { $_ -cmatch $pattern }).Count -ne 1) { throw 'CONTROL_IDENTITY' }
    }
}
