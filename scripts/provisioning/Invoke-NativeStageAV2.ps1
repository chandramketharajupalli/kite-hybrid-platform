# Versioned owner-console Stage A adapter. Default validates only; historical V1 remains unchanged.
[CmdletBinding()]
param(
    [string]$ServerHost, [int]$Port, [string]$ClusterIdentifier, [string]$DataDirectory,
    [string]$Administrator, [string]$JavaHome, [string]$JdbcJar, [string]$EvidenceRoot,
    [string]$ApprovedContractSha256, [string]$ExecutionApprovalId,
    [string]$AdministrativeDatabase='postgres', [string]$Stage='A',
    [string]$CredentialReference, [string]$Sql, [switch]$Execute, [switch]$DryRun
)

function Stop-StageAV2 { throw 'Native Stage A v2 preflight rejected.' }
function Test-StageAV2Console([bool]$InputRedirected, [bool]$OutputRedirected) {
    if ($InputRedirected -or $OutputRedirected) { Stop-StageAV2 }
    return $true
}
function Test-StageAV2Path([string]$Path, [bool]$Directory=$false, [bool]$Restricted=$false) {
    if ($Path -notmatch '^[A-Za-z]:[\\/]' -or $Path.Substring(2).Contains(':') -or $Path -match '[\r\n;]') { Stop-StageAV2 }
    $full=[IO.Path]::GetFullPath($Path)
    $item=Get-Item -LiteralPath $full -Force -ErrorAction Stop
    if ($item.PSIsContainer -ne $Directory) { Stop-StageAV2 }
    if (-not $Directory -and $item.Length -eq 0) { Stop-StageAV2 }
    $part=$item
    while ($null -ne $part) {
        if ($part.Attributes -band [IO.FileAttributes]::ReparsePoint) { Stop-StageAV2 }
        $part=if ($part -is [IO.FileInfo]) { $part.Directory } else { $part.Parent }
    }
    if ($Restricted) {
        $allowed=@([Security.Principal.WindowsIdentity]::GetCurrent().User.Value,'S-1-5-18','S-1-5-32-544')
        $acl=Get-Acl -LiteralPath $full -ErrorAction Stop
        if (-not $acl.AreAccessRulesProtected -or $acl.GetOwner([Security.Principal.SecurityIdentifier]).Value -notin $allowed) { Stop-StageAV2 }
        foreach ($rule in $acl.GetAccessRules($true,$true,[Security.Principal.SecurityIdentifier])) {
            if ($rule.AccessControlType -eq 'Allow' -and $rule.IdentityReference.Value -notin $allowed) { Stop-StageAV2 }
        }
    }
    return $full
}
function Resolve-StageAV2Contract([string]$ApprovedDigest) {
    # Bootstrap the module from an independently supplied digest, never from a freshly calculated approval.
    if ($ApprovedDigest -cnotmatch '^[a-fA-F0-9]{64}$') { Stop-StageAV2 }
    $root=[IO.Path]::GetFullPath((Join-Path $PSScriptRoot '../..'))
    $contractFile=Test-StageAV2Path (Join-Path $PSScriptRoot 'native-current-v2.json')
    if ((Get-FileHash -LiteralPath $contractFile -Algorithm SHA256).Hash -ine $ApprovedDigest) { Stop-StageAV2 }
    if ((Get-Item -LiteralPath $contractFile).Length -gt 1048576) { Stop-StageAV2 }
    $candidate=Get-Content -LiteralPath $contractFile -Raw | ConvertFrom-Json
    if ($candidate.schemaVersion -cne 'NativeProvisioning.v2' -or $candidate.revision -cne 'phase-14.49c-r1') { Stop-StageAV2 }
    $moduleRelative='scripts/provisioning/NativeProvisioningV2.psm1'
    $moduleEntries=@($candidate.artifacts | Where-Object { $_.path -ieq $moduleRelative })
    if ($moduleEntries.Count -ne 1 -or $moduleEntries[0].path -cne $moduleRelative -or
        $moduleEntries[0].sha256 -cnotmatch '^[a-fA-F0-9]{64}$') { Stop-StageAV2 }
    $module=Test-StageAV2Path (Join-Path $root $moduleRelative)
    if ((Get-Item -LiteralPath $module).Length -ne [long]$moduleEntries[0].bytes -or
        (Get-FileHash -LiteralPath $module -Algorithm SHA256).Hash -ine $moduleEntries[0].sha256) { Stop-StageAV2 }
    Import-Module $module -Force
    return Get-NativeCurrentContract -RepositoryRoot $root -ApprovedContractSha256 $ApprovedDigest
}
function Test-StageAV2Configuration($Settings) {
    try {
        $ErrorActionPreference='Stop'
        $root=[IO.Path]::GetFullPath((Join-Path $PSScriptRoot '../..'))
        $expected=@{ServerHost='127.0.0.1';Port='55432';ClusterIdentifier='7702826009631100992';DataDirectory='D:/Yogendra/pg18-test-cluster/data';Administrator='evidence_fixture_admin';AdministrativeDatabase='postgres';Stage='A'}
        foreach ($key in $expected.Keys) { if ([string]$Settings.$key -cne $expected[$key]) { Stop-StageAV2 } }
        if ($Settings.CredentialReference -or $Settings.Sql -or $Settings.ApprovedContractSha256 -cnotmatch '^[a-fA-F0-9]{64}$') { Stop-StageAV2 }
        foreach ($name in @('JAVA_TOOL_OPTIONS','JDK_JAVA_OPTIONS','_JAVA_OPTIONS','CLASSPATH')) {
            if (Test-Path ('Env:'+ $name)) { Stop-StageAV2 }
        }
        $contract=Resolve-StageAV2Contract $Settings.ApprovedContractSha256
        if ($contract.schemaVersion -cne 'NativeProvisioning.v2' -or $contract.revision -cne 'phase-14.49c-r1') { Stop-StageAV2 }
        $java=Test-StageAV2Path (Join-Path $Settings.JavaHome 'bin/java.exe')
        $javac=Test-StageAV2Path (Join-Path $Settings.JavaHome 'bin/javac.exe')
        $release=Test-StageAV2Path (Join-Path $Settings.JavaHome 'release')
        if ((Get-Item $java).VersionInfo.ProductVersion -notmatch '^21\.' -or
            (Get-Item $javac).VersionInfo.ProductVersion -notmatch '^21\.' -or
            (Get-Content -LiteralPath $release -Raw) -notmatch '(?m)^JAVA_VERSION="21(?:\.|\")') { Stop-StageAV2 }
        $jar=Test-StageAV2Path $Settings.JdbcJar
        if ((Get-FileHash -LiteralPath $jar -Algorithm SHA256).Hash -cne '1981B31D3993C58702783C1CDDF10A34E48C1F413D70FF1CB6DEF0A143484647') { Stop-StageAV2 }
        $evidence=Test-StageAV2Path $Settings.EvidenceRoot $true $true
        if ($evidence.StartsWith($root+'\',[StringComparison]::OrdinalIgnoreCase) -or $evidence -ieq $root) { Stop-StageAV2 }
        $null=Test-StageAV2Path (Join-Path $PSScriptRoot 'stage-a/NativeStageA.java')
        return $true
    } catch { Stop-StageAV2 }
}
function Test-StageAV2ExecutionApproval([string]$ApprovalId) {
    # An audit reference to separately granted owner authorization; never an authentication token.
    if ($ApprovalId -cnotmatch '^[A-Za-z0-9][A-Za-z0-9._:-]{0,127}$') { Stop-StageAV2 }
    return $true
}
function Get-StageAV2JavaArguments([string]$Classes,[string]$Driver,[string]$OutputDirectory) {
    return @('-Duser.timezone=UTC','-cp',($Classes+';'+$Driver),'NativeStageA','--live',
        '127.0.0.1','55432','7702826009631100992','D:/Yogendra/pg18-test-cluster/data',$OutputDirectory,'evidence_fixture_admin')
}
function Get-StageAV2ExitCode([int]$ChildExit) { return $ChildExit }
function Write-StageAV2File([string]$Path,[string]$Text) {
    $stream=[IO.File]::Open($Path,[IO.FileMode]::CreateNew,[IO.FileAccess]::Write,[IO.FileShare]::None)
    try { $bytes=[Text.Encoding]::UTF8.GetBytes($Text); $stream.Write($bytes,0,$bytes.Length) } finally { $stream.Dispose() }
}
function Invoke-StageAV2OwnerAttempt($Settings) {
    $ErrorActionPreference='Stop'
    $null=Test-StageAV2Console ([Console]::IsInputRedirected) ([Console]::IsOutputRedirected)
    $null=Test-StageAV2ExecutionApproval $Settings.ExecutionApprovalId
    $null=Test-StageAV2Configuration $Settings
    # Full current-worktree verification replaces the historical one-file-only gate.
    Write-StageAV2File (Join-Path $Settings.EvidenceRoot 'stage-a-attempt.marker') 'Single owner-authorized Stage A attempt; no retries.'
    $output=Join-Path $Settings.EvidenceRoot ('stage-a-v2-'+[Guid]::NewGuid().ToString('N'))
    $null=New-Item -ItemType Directory -Path $output
    $acl=New-Object Security.AccessControl.DirectorySecurity
    $sid=[Security.Principal.WindowsIdentity]::GetCurrent().User
    $acl.SetOwner($sid); $acl.SetAccessRuleProtection($true,$false)
    $acl.AddAccessRule((New-Object Security.AccessControl.FileSystemAccessRule($sid,'FullControl','ContainerInherit, ObjectInherit','None','Allow')))
    [IO.Directory]::SetAccessControl($output,$acl)
    $classes=Join-Path $output 'classes'; $null=New-Item -ItemType Directory -Path $classes
    $java=Join-Path $Settings.JavaHome 'bin/java.exe'; $javac=Join-Path $Settings.JavaHome 'bin/javac.exe'
    $source=Join-Path $PSScriptRoot 'stage-a/NativeStageA.java'
    $contractFile=Join-Path $PSScriptRoot 'native-current-v2.json'
    Write-StageAV2File (Join-Path $output 'approved-contract-sha256.txt') $Settings.ApprovedContractSha256.ToUpperInvariant()
    Write-StageAV2File (Join-Path $output 'execution-approval-reference.txt') $Settings.ExecutionApprovalId
    Write-StageAV2File (Join-Path $output 'current-contract.json') ([IO.File]::ReadAllText($contractFile))
    $fingerprints=@((Get-FileHash -LiteralPath $PSCommandPath,$source,(Join-Path $PSScriptRoot 'Test-NativeStageAV2.ps1'),(Join-Path $PSScriptRoot 'stage-a/NativeStageATest.java'),$Settings.JdbcJar -Algorithm SHA256 | ForEach-Object { $_.Hash+' '+[IO.Path]::GetFileName($_.Path) }))
    Write-StageAV2File (Join-Path $output 'input-fingerprints.txt') ($fingerprints -join "`r`n")
    Write-StageAV2File (Join-Path $output 'historical-preservation-manifest.csv') ([IO.File]::ReadAllText((Join-Path $PSScriptRoot 'stage-a-preserved-inputs.csv')))
    # Compile only the unchanged bounded Stage A harness; never the Spring application.
    $compileArgs=@('-proc:none','--release','21','-d',$classes,$source)
    $ErrorActionPreference='Continue'
    & $javac @compileArgs *> $null
    $compileExit=$LASTEXITCODE
    $ErrorActionPreference='Stop'
    Write-StageAV2File (Join-Path $output 'compile-status.txt') ('exit='+$compileExit)
    if ($compileExit -ne 0) { $script:StageAV2ExitCode=21; return }
    $compiled=@(Get-ChildItem -LiteralPath $classes -File | ForEach-Object { (Get-FileHash -LiteralPath $_.FullName -Algorithm SHA256).Hash+' '+$_.Name })
    Write-StageAV2File (Join-Path $output 'compiled-fingerprints.txt') ($compiled -join "`r`n")
    $queryArgs=@('-Duser.timezone=UTC','-cp',$classes,'NativeStageA','--queries')
    $queryText=& $java @queryArgs
    if ($LASTEXITCODE -ne 0) { $script:StageAV2ExitCode=21; return }
    Write-StageAV2File (Join-Path $output 'queries.txt') ($queryText -join "`r`n")
    $null=Test-StageAV2Configuration $Settings
    $arguments=@(Get-StageAV2JavaArguments $classes $Settings.JdbcJar $output)
    # Inherit the verified owner console: Java owns masked input; no credential files or arguments.
    & $java @arguments
    $childExit=$LASTEXITCODE
    Write-StageAV2File (Join-Path $output 'process-status.txt') ('exit='+$childExit)
    $null=Test-StageAV2Configuration $Settings
    Write-StageAV2File (Join-Path $output 'preservation-after.txt') 'Current v2 contract, exact worktree, historical artifacts and migration hashes verified unchanged.'
    Write-Output ('Stage A v2 sanitized evidence: '+$output)
    $script:StageAV2ExitCode=Get-StageAV2ExitCode $childExit
}
if ($MyInvocation.InvocationName -ne '.') {
    try {
        if ($Execute -and $DryRun) { Stop-StageAV2 }
        $settings=[pscustomobject]@{ServerHost=$ServerHost;Port=$Port;ClusterIdentifier=$ClusterIdentifier;DataDirectory=$DataDirectory;Administrator=$Administrator;JavaHome=$JavaHome;JdbcJar=$JdbcJar;EvidenceRoot=$EvidenceRoot;AdministrativeDatabase=$AdministrativeDatabase;Stage=$Stage;CredentialReference=$CredentialReference;Sql=$Sql;ApprovedContractSha256=$ApprovedContractSha256;ExecutionApprovalId=$ExecutionApprovalId}
        if ($Execute) {
            $script:StageAV2ExitCode=20
            Invoke-StageAV2OwnerAttempt $settings
            exit $script:StageAV2ExitCode
        }
        $null=Test-StageAV2Configuration $settings
        Write-Output 'NATIVE_STAGE_A_V2_DRY_RUN_VALIDATED; connected=false; execution=false; operationalReadiness=NO_GO'
    } catch {
        Write-Output 'NATIVE_STAGE_A_V2_REJECTED; noRetry=true; operationalReadiness=NO_GO'
        exit 20
    }
}
