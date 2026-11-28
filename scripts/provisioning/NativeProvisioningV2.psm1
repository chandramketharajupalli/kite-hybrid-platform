# Phase 14.49C: offline current-state validation. No refresh, database or process-start operation.
$script:CurrentRoot = [IO.Path]::GetFullPath((Join-Path $PSScriptRoot '../..'))
$script:ContractRelative = 'scripts/provisioning/native-current-v2.json'
function Deny-CurrentContract { throw 'Native current-state contract rejected.' }
function Assert-CurrentJson([string]$Json) {
    # The framework JSON reader retains member occurrences, unlike ConvertFrom-Json's last-value semantics.
    Add-Type -AssemblyName System.Runtime.Serialization
    $reader=[System.Runtime.Serialization.Json.JsonReaderWriterFactory]::CreateJsonReader([Text.Encoding]::UTF8.GetBytes($Json),[System.Xml.XmlDictionaryReaderQuotas]::Max)
    $stack=New-Object System.Collections.Stack
    try {
        while ($reader.Read()) {
            if ($reader.NodeType -eq [System.Xml.XmlNodeType]::Element) {
                if ($stack.Count -and $stack.Peek().type -eq 'object') {
                    $name=$reader.GetAttribute('item');if($null -eq $name){$name=$reader.LocalName}
                    if ($stack.Peek().keys.ContainsKey($name)) { Deny-CurrentContract }
                    $stack.Peek().keys[$name]=$true
                }
                if (-not $reader.IsEmptyElement) {$stack.Push(@{type=$reader.GetAttribute('type');keys=@{}})}
            } elseif ($reader.NodeType -eq [System.Xml.XmlNodeType]::EndElement) { $null=$stack.Pop() }
        }
    } finally {$reader.Dispose()}
}
function Assert-CurrentFields($Value, [string[]]$Fields) {
    if ($null -eq $Value -or @(Compare-Object -CaseSensitive @($Value.PSObject.Properties.Name | Sort-Object) @($Fields | Sort-Object)).Count) { Deny-CurrentContract }
}
function Assert-CurrentList($Actual, $Expected) {
    if ($null -eq $Actual -or @($Actual).Count -ne @($Expected).Count -or
        @(Compare-Object -CaseSensitive @($Actual | Sort-Object) @($Expected | Sort-Object)).Count) { Deny-CurrentContract }
}
function Resolve-CurrentArtifact([string]$Root, [string]$Relative) {
    if ([string]::IsNullOrWhiteSpace($Relative) -or $Relative -match '[\\:\x00-\x1f]' -or $Relative.StartsWith('/') -or
        @($Relative.Split('/') | Where-Object { $_ -in @('', '.', '..') }).Count) { Deny-CurrentContract }
    $full = [IO.Path]::GetFullPath((Join-Path $Root $Relative))
    if (-not $full.StartsWith($Root.TrimEnd('\') + '\', [StringComparison]::OrdinalIgnoreCase)) { Deny-CurrentContract }
    $item = Get-Item -LiteralPath $full -Force -ErrorAction Stop
    if ($item.PSIsContainer) { Deny-CurrentContract }
    for ($part = $item; $null -ne $part;) {
        if ($part.Attributes -band [IO.FileAttributes]::ReparsePoint) { Deny-CurrentContract }
        $part = if ($part -is [IO.FileInfo]) { $part.Directory } else { $part.Parent }
    }
    return $item
}
function Assert-CurrentShape($Contract) {
    Assert-CurrentFields $Contract @('schemaVersion','revision','implementationPhase','baseline','branch','replacementApproval','runtimeArtifactsApproved','resources','safety','stageA','historicalEvidence','worktree','artifacts')
    foreach($key in @('schemaVersion','revision','implementationPhase','baseline','branch','replacementApproval')) {
        if ($Contract.$key -isnot [string]) { Deny-CurrentContract }
    }
    if ($Contract.schemaVersion -cne 'NativeProvisioning.v2' -or $Contract.revision -cne 'phase-14.49c-r1' -or
        $Contract.implementationPhase -cne 'PHASE_14_49A' -or $Contract.baseline -cne '3090124c15b5bf6deb2cf745807e1b892c1ba889' -or
        $Contract.branch -cne 'develop' -or $Contract.replacementApproval -cne 'EXPLICIT_OWNER_DIGEST_AND_NEW_REVISION' -or
        $Contract.runtimeArtifactsApproved -isnot [bool] -or $Contract.runtimeArtifactsApproved) { Deny-CurrentContract }
    $resources = @{primaryUrl='jdbc:postgresql://127.0.0.1:55432/phase1447o_app_dev';primaryUser='phase1447o_app_runtime';registryUrl='jdbc:postgresql://127.0.0.1:55432/phase1447o_registry_dev';registryUser='phase1447o_registry_runtime';migrationUser='phase1447o_migrator'}
    Assert-CurrentFields $Contract.resources @($resources.Keys)
    foreach ($key in $resources.Keys) { if ($Contract.resources.$key -isnot [string] -or $Contract.resources.$key -cne $resources[$key]) { Deny-CurrentContract } }
    $safety = @{profiles='development,entra-development';mode='PAPER';emergencyStop='true';liveTrading='false';brokerRest='false';orderExecution='false';riskExecution='false';flyway='false';sqlInitialization='never';tls='true';credentialReferences='DISTINCT_EXTERNAL_OWNER_APPROVED'}
    Assert-CurrentFields $Contract.safety @($safety.Keys)
    foreach ($key in $safety.Keys) { if ($Contract.safety.$key -isnot [string] -or $Contract.safety.$key -cne $safety[$key]) { Deny-CurrentContract } }
    Assert-CurrentFields $Contract.stageA @('host','port','version','clusterIdentifier','dataDirectory','administrator','administrativeDatabase','readOnlyDatabases','absentDatabases','absentRoles','operations','executionApprovalRequired')
    $target=@{host='127.0.0.1';port='55432';version='18.6';clusterIdentifier='7702826009631100992';dataDirectory='D:/Yogendra/pg18-test-cluster/data';administrator='evidence_fixture_admin';administrativeDatabase='postgres'}
    foreach ($key in $target.Keys) { if ($Contract.stageA.$key -isnot [string] -or $Contract.stageA.$key -cne $target[$key]) { Deny-CurrentContract } }
    if ($Contract.stageA.executionApprovalRequired -isnot [bool] -or -not $Contract.stageA.executionApprovalRequired) { Deny-CurrentContract }
    Assert-CurrentList $Contract.stageA.readOnlyDatabases @('postgres','evidence_fixture_flyway13','evidence_fixture_flyway14')
    Assert-CurrentList $Contract.stageA.absentDatabases @('phase1447o_app_dev','phase1447o_registry_dev')
    Assert-CurrentList $Contract.stageA.absentRoles @('phase1447o_migrator','phase1447o_app_runtime','phase1447o_registry_runtime')
    Assert-CurrentList $Contract.stageA.operations @('FIXED_READ_ONLY_IDENTITY_AND_CATALOG_QUERIES','FIXED_READ_ONLY_RETAINED_HISTORY_QUERIES','ROLLBACK_AND_CLOSE')
    Assert-CurrentList $Contract.historicalEvidence @('scripts/provisioning/stage-a-preserved-inputs.csv','scripts/provisioning/migration-inputs.csv','docs/reviews/master-architecture-review/preservation.csv','docs/reviews/phase-14.49b/report.txt')
    Assert-CurrentFields $Contract.worktree @('modified','untracked')
    if ($null -eq $Contract.worktree.modified -or $null -eq $Contract.worktree.untracked -or $null -eq $Contract.artifacts -or @($Contract.artifacts).Count -lt 49) { Deny-CurrentContract }
    $paths=@{}
    foreach ($artifact in $Contract.artifacts) {
        Assert-CurrentFields $artifact @('path','bytes','sha256')
        if ($artifact.path -isnot [string] -or $artifact.sha256 -isnot [string] -or $artifact.sha256 -cnotmatch '^[A-F0-9]{64}$' -or
            $artifact.bytes -isnot [ValueType] -or $artifact.bytes -is [bool] -or [decimal]$artifact.bytes -le 0 -or
            [decimal]$artifact.bytes -ne [long]$artifact.bytes -or $paths.ContainsKey($artifact.path) -or $artifact.path -ieq $script:ContractRelative -or
            $artifact.path -match '(^|/)(target|\.git)(/|$)') { Deny-CurrentContract }
        $paths[$artifact.path]=$true
    }
    $required=@('.gitattributes','.gitignore','pom.xml','apps/trading-core/pom.xml','scripts/Start-NativeDevelopment.ps1','scripts/Test-NativeDevelopment.ps1','scripts/native-development.example.json',
        'scripts/provisioning/NativeProvisioningV2.psm1','scripts/provisioning/Invoke-NativeStageAV2.ps1','scripts/provisioning/Test-NativeCurrentContract.ps1','scripts/provisioning/Test-NativeStageAV2.ps1',
        'scripts/provisioning/stage-a/NativeStageA.java','scripts/provisioning/stage-a/NativeStageATest.java','scripts/provisioning/Invoke-NativeStageA.ps1','scripts/provisioning/NativeProvisioning.psm1',
        'apps/trading-core/src/main/java/com/kitehybrid/platform/config/DevelopmentDataSourceGuard.java','apps/trading-core/src/main/java/com/kitehybrid/platform/config/DevelopmentDataSourceConfiguration.java',
        'apps/trading-core/src/main/java/com/kitehybrid/platform/bootstrap/TradingCoreApplication.java','apps/trading-core/src/main/resources/application.yml','apps/trading-core/src/main/resources/application-entra-development.yml',
        'docs/runbooks/entra-development-authentication.md','docs/runbooks/native-development-provisioning.md','docs/runbooks/native-stage-a-preflight.md','docs/runbooks/native-current-contract-v2.md',
        'apps/trading-core/src/integrationTest/java/com/kitehybrid/platform/EntraDevelopmentAuthenticationFlowTest.java',
        'apps/trading-core/src/integrationTest/java/com/kitehybrid/platform/EntraOperatorSessionEstablishmentTest.java',
        'apps/trading-core/src/integrationTest/java/com/kitehybrid/platform/PostgresEvidenceSnapshotHardeningTest.java',
        'apps/trading-core/src/integrationTest/java/com/kitehybrid/platform/PostgresEvidenceSnapshotTest.java',
        'apps/trading-core/src/integrationTest/java/com/kitehybrid/platform/PostgresOperatorSessionRegistryTest.java',
        'scripts/provisioning/historical/phase-14.48a/Start-NativeDevelopment.ps1','scripts/provisioning/historical/phase-14.48a/Test-NativeDevelopment.ps1','scripts/provisioning/historical/phase-14.48a/native-development.example.json') + @($Contract.historicalEvidence)
    foreach ($path in $required) { if (-not $paths.ContainsKey($path)) { Deny-CurrentContract } }
    $seen=@{}
    foreach ($path in @($Contract.worktree.modified) + @($Contract.worktree.untracked)) {
        if ($path -isnot [string] -or $seen.ContainsKey($path) -or (-not $paths.ContainsKey($path) -and $path -cne $script:ContractRelative)) { Deny-CurrentContract }
        $seen[$path]=$true
    }
    if ($script:ContractRelative -cnotin $Contract.worktree.untracked) { Deny-CurrentContract }
}
function Assert-CurrentFiles($Contract, [string]$RepositoryRoot) {
    foreach ($artifact in $Contract.artifacts) {
        $file=Resolve-CurrentArtifact $RepositoryRoot $artifact.path
        if ($file.Length -ne [long]$artifact.bytes -or (Get-FileHash -LiteralPath $file.FullName -Algorithm SHA256).Hash -cne $artifact.sha256) { Deny-CurrentContract }
    }
    # Retain the independent migration contract, including its exact fourteen-file set.
    $migrations=@(Import-Csv -LiteralPath (Join-Path $RepositoryRoot 'scripts/provisioning/migration-inputs.csv'))
    if ($migrations.Count -ne 14) { Deny-CurrentContract }
    $seen=@()
    foreach ($migration in $migrations) {
        if ([int]$migration.version -notin 1..14 -or $migration.version -in $seen) { Deny-CurrentContract }
        $seen += $migration.version
        $file=Resolve-CurrentArtifact $RepositoryRoot ('apps/trading-core/src/main/resources/'+$migration.path)
        if ((Get-FileHash -LiteralPath $file.FullName -Algorithm SHA256).Hash -cne $migration.sha256) { Deny-CurrentContract }
    }
    $resourceRoot=Join-Path $RepositoryRoot 'apps/trading-core/src/main/resources'
    $actual=@(Get-ChildItem -LiteralPath (Join-Path $resourceRoot 'db') -Recurse -Filter 'V*__*.sql' | ForEach-Object {$_.FullName.Substring($resourceRoot.Length+1).Replace('\','/')})
    Assert-CurrentList $actual @($migrations.path)
}
function Assert-CurrentIndexFlags($Flags) {
    if (@($Flags | Where-Object {$_ -cmatch '^[a-zS] '}).Count) { Deny-CurrentContract }
}
function Get-CurrentGitState([string]$Root) {
    $head=@(& git --no-optional-locks -C $Root rev-parse HEAD 2>$null); if ($LASTEXITCODE -ne 0 -or $head.Count -ne 1) { Deny-CurrentContract }
    $branch=@(& git --no-optional-locks -C $Root branch --show-current 2>$null); if ($LASTEXITCODE -ne 0 -or $branch.Count -ne 1) { Deny-CurrentContract }
    $staged=@(& git --no-optional-locks -C $Root diff --no-ext-diff --no-textconv --cached --name-only 2>$null); if ($LASTEXITCODE -ne 0) { Deny-CurrentContract }
    $modified=@(& git --no-optional-locks -C $Root diff --no-ext-diff --no-textconv HEAD --name-only 2>$null); if ($LASTEXITCODE -ne 0) { Deny-CurrentContract }
    $untracked=@(& git --no-optional-locks -C $Root ls-files --others --exclude-standard 2>$null); if ($LASTEXITCODE -ne 0) { Deny-CurrentContract }
    $flags=@(& git --no-optional-locks -C $Root ls-files -v 2>$null); if ($LASTEXITCODE -ne 0) { Deny-CurrentContract }
    Assert-CurrentIndexFlags $flags
    return [pscustomobject]@{head=$head[0];branch=$branch[0];staged=$staged;modified=$modified;untracked=$untracked}
}
function Assert-CurrentGitState($Contract, $State) {
    if ($State.head -cne $Contract.baseline -or $State.branch -cne $Contract.branch -or @($State.staged).Count) { Deny-CurrentContract }
    Assert-CurrentList @($State.modified) @($Contract.worktree.modified)
    Assert-CurrentList @($State.untracked) @($Contract.worktree.untracked)
}
function Get-NativeCurrentContract {
    param([string]$RepositoryRoot=$script:CurrentRoot, [string]$ApprovedContractSha256)
    try {
        $ErrorActionPreference='Stop'
        if ($ApprovedContractSha256 -cnotmatch '^[A-Fa-f0-9]{64}$') { Deny-CurrentContract }
        $root=[IO.Path]::GetFullPath($RepositoryRoot)
        $file=Resolve-CurrentArtifact $root $script:ContractRelative
        if ($file.Length -gt 1048576 -or (Get-FileHash -LiteralPath $file.FullName -Algorithm SHA256).Hash -cne $ApprovedContractSha256.ToUpperInvariant()) { Deny-CurrentContract }
        $json=Get-Content -LiteralPath $file.FullName -Raw
        Assert-CurrentJson $json
        $contract=$json | ConvertFrom-Json
        Assert-CurrentShape $contract
        Assert-CurrentFiles $contract $root
        Assert-CurrentGitState $contract (Get-CurrentGitState $root)
        return $contract
    } catch { Deny-CurrentContract }
}
Export-ModuleMember -Function Get-NativeCurrentContract
