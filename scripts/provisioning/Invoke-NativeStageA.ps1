# Owner-console Stage A only. Default is validation without Java or PostgreSQL execution.
[CmdletBinding()]
param(
    [string]$ServerHost, [int]$Port, [string]$ClusterIdentifier, [string]$DataDirectory,
    [string]$Administrator, [string]$JavaHome, [string]$JdbcJar, [string]$EvidenceRoot,
    [string]$AdministrativeDatabase='postgres', [string]$Stage='A',
    [string]$CredentialReference, [string]$Sql, [switch]$Execute, [switch]$DryRun
)

function Stop-StageA { throw 'Native Stage A preflight rejected.' }
function Test-StageAConsole([bool]$InputRedirected, [bool]$OutputRedirected) {
    if ($InputRedirected -or $OutputRedirected) { Stop-StageA }
    return $true
}
function Test-StageAPath([string]$Path, [bool]$Directory=$false, [bool]$Restricted=$false) {
    if ($Path -notmatch '^[A-Za-z]:[\\/]' -or $Path.Substring(2).Contains(':') -or $Path -match '[\r\n;]') { Stop-StageA }
    $full=[IO.Path]::GetFullPath($Path)
    $item=Get-Item -LiteralPath $full -Force -ErrorAction Stop
    if ($item.PSIsContainer -ne $Directory) { Stop-StageA }
    if (-not $Directory -and $item.Length -eq 0) { Stop-StageA }
    $part=$item
    while ($null -ne $part) {
        if ($part.Attributes -band [IO.FileAttributes]::ReparsePoint) { Stop-StageA }
        $part=if ($part -is [IO.FileInfo]) { $part.Directory } else { $part.Parent }
    }
    if ($Restricted) {
        $allowed=@([Security.Principal.WindowsIdentity]::GetCurrent().User.Value,'S-1-5-18','S-1-5-32-544')
        $acl=Get-Acl -LiteralPath $full -ErrorAction Stop
        if (-not $acl.AreAccessRulesProtected -or $acl.GetOwner([Security.Principal.SecurityIdentifier]).Value -notin $allowed) { Stop-StageA }
        foreach ($rule in $acl.GetAccessRules($true,$true,[Security.Principal.SecurityIdentifier])) {
            if ($rule.AccessControlType -eq 'Allow' -and $rule.IdentityReference.Value -notin $allowed) { Stop-StageA }
        }
    }
    return $full
}
function Test-StageAConfiguration($Settings) {
    try {
        $ErrorActionPreference='Stop'
        $root=[IO.Path]::GetFullPath((Join-Path $PSScriptRoot '../..'))
        $expected=@{ServerHost='127.0.0.1';Port='55432';ClusterIdentifier='7702826009631100992';DataDirectory='D:/Yogendra/pg18-test-cluster/data';Administrator='evidence_fixture_admin';AdministrativeDatabase='postgres';Stage='A'}
        foreach ($key in $expected.Keys) { if ([string]$Settings.$key -cne $expected[$key]) { Stop-StageA } }
        if ($Settings.CredentialReference -or $Settings.Sql) { Stop-StageA }
        foreach ($name in @('JAVA_TOOL_OPTIONS','JDK_JAVA_OPTIONS','_JAVA_OPTIONS','CLASSPATH')) {
            if (Test-Path ('Env:'+ $name)) { Stop-StageA }
        }
        $manifest=Join-Path $PSScriptRoot 'stage-a-preserved-inputs.csv'
        if ((Get-FileHash $manifest -Algorithm SHA256).Hash -cne '8FFFD101AA928F228F5F27C186BA8F0ABC0994FBCE2B5E7925DD95B15450B7A6') { Stop-StageA }
        $inputs=@(Import-Csv $manifest)
        if ($inputs.Count -ne 12) { Stop-StageA }
        foreach ($input in $inputs) {
            if ((Get-FileHash -LiteralPath (Join-Path $root $input.Path) -Algorithm SHA256).Hash -cne $input.SHA256) { Stop-StageA }
        }
        Import-Module (Join-Path $PSScriptRoot 'NativeProvisioning.psm1') -Force
        $null=Get-NativeProvisioningPlan -RepositoryRoot $root
        $java=Test-StageAPath (Join-Path $Settings.JavaHome 'bin/java.exe')
        $javac=Test-StageAPath (Join-Path $Settings.JavaHome 'bin/javac.exe')
        $release=Test-StageAPath (Join-Path $Settings.JavaHome 'release')
        if ((Get-Item $java).VersionInfo.ProductVersion -notmatch '^21\.' -or
            (Get-Item $javac).VersionInfo.ProductVersion -notmatch '^21\.' -or
            (Get-Content $release -Raw) -notmatch '(?m)^JAVA_VERSION="21(?:\.|\")') { Stop-StageA }
        $jar=Test-StageAPath $Settings.JdbcJar
        if ((Get-FileHash $jar -Algorithm SHA256).Hash -cne '1981B31D3993C58702783C1CDDF10A34E48C1F413D70FF1CB6DEF0A143484647') { Stop-StageA }
        $evidence=Test-StageAPath $Settings.EvidenceRoot $true $true
        if ($evidence.StartsWith($root+'\',[StringComparison]::OrdinalIgnoreCase) -or $evidence -ieq $root) { Stop-StageA }
        $null=Test-StageAPath (Join-Path $PSScriptRoot 'stage-a/NativeStageA.java')
        return $true
    } catch { Stop-StageA }
}
function Get-StageAJavaArguments([string]$Classes,[string]$Driver,[string]$OutputDirectory) {
    return @('-Duser.timezone=UTC','-cp',($Classes+';'+$Driver),'NativeStageA','--live',
        '127.0.0.1','55432','7702826009631100992','D:/Yogendra/pg18-test-cluster/data',$OutputDirectory,'evidence_fixture_admin')
}
function Get-StageAExitCode([int]$ChildExit) { return $ChildExit }
function Write-StageAFile([string]$Path,[string]$Text) {
    $stream=[IO.File]::Open($Path,[IO.FileMode]::CreateNew,[IO.FileAccess]::Write,[IO.FileShare]::None)
    try { $bytes=[Text.Encoding]::UTF8.GetBytes($Text); $stream.Write($bytes,0,$bytes.Length) } finally { $stream.Dispose() }
}
function Invoke-StageAOwnerAttempt($Settings) {
    $ErrorActionPreference='Stop'
    $null=Test-StageAConsole ([Console]::IsInputRedirected) ([Console]::IsOutputRedirected)
    $null=Test-StageAConfiguration $Settings
    $root=[IO.Path]::GetFullPath((Join-Path $PSScriptRoot '../..'))
    # Read-only Git checks. No staging, configuration changes or remote operations.
    $head=& git -C $root rev-parse HEAD 2>$null; $headExit=$LASTEXITCODE
    $branch=& git -C $root branch --show-current 2>$null; $branchExit=$LASTEXITCODE
    $staged=@(& git -C $root diff --cached --name-only 2>$null); $indexExit=$LASTEXITCODE
    $tracked=@(& git -C $root diff --name-only 2>$null); $trackedExit=$LASTEXITCODE
    if ($headExit -ne 0 -or $branchExit -ne 0 -or $indexExit -ne 0 -or $trackedExit -ne 0 -or
        $head -cne '3090124c15b5bf6deb2cf745807e1b892c1ba889' -or $branch -cne 'develop' -or $staged.Count -or
        $tracked.Count -ne 1 -or $tracked[0] -cne 'docs/runbooks/entra-development-authentication.md') { Stop-StageA }
    # A consumed marker prevents accidental rerun using this evidence root, including after a timeout.
    Write-StageAFile (Join-Path $Settings.EvidenceRoot 'stage-a-attempt.marker') 'Single owner-authorized Stage A attempt; no retries.'
    $output=Join-Path $Settings.EvidenceRoot ('stage-a-'+[Guid]::NewGuid().ToString('N'))
    $null=New-Item -ItemType Directory -Path $output
    $acl=New-Object Security.AccessControl.DirectorySecurity
    $sid=[Security.Principal.WindowsIdentity]::GetCurrent().User
    $acl.SetOwner($sid); $acl.SetAccessRuleProtection($true,$false)
    $acl.AddAccessRule((New-Object Security.AccessControl.FileSystemAccessRule($sid,'FullControl','ContainerInherit, ObjectInherit','None','Allow')))
    [IO.Directory]::SetAccessControl($output,$acl)
    $classes=Join-Path $output 'classes'; $null=New-Item -ItemType Directory -Path $classes
    $java=Join-Path $Settings.JavaHome 'bin/java.exe'; $javac=Join-Path $Settings.JavaHome 'bin/javac.exe'
    $source=Join-Path $PSScriptRoot 'stage-a/NativeStageA.java'
    $fingerprints=@((Get-FileHash $PSCommandPath,$source,(Join-Path $PSScriptRoot 'Test-NativeStageA.ps1'),(Join-Path $PSScriptRoot 'stage-a/NativeStageATest.java'),$Settings.JdbcJar -Algorithm SHA256 | ForEach-Object { $_.Hash+' '+[IO.Path]::GetFileName($_.Path) }))
    Write-StageAFile (Join-Path $output 'input-fingerprints.txt') ($fingerprints -join "`r`n")
    Write-StageAFile (Join-Path $output 'preservation-before.csv') ([IO.File]::ReadAllText((Join-Path $PSScriptRoot 'stage-a-preserved-inputs.csv')))
    # Standard JDK only, annotation processors disabled; no build system or dependency acquisition.
    $compileArgs=@('-proc:none','--release','21','-d',$classes,$source)
    $ErrorActionPreference='Continue'
    & $javac @compileArgs *> $null
    $compileExit=$LASTEXITCODE
    $ErrorActionPreference='Stop'
    Write-StageAFile (Join-Path $output 'compile-status.txt') ('exit='+$compileExit)
    if ($compileExit -ne 0) { $script:StageAExitCode=21; return }
    $compiled=@(Get-ChildItem $classes -File | ForEach-Object { (Get-FileHash $_.FullName -Algorithm SHA256).Hash+' '+$_.Name })
    Write-StageAFile (Join-Path $output 'compiled-fingerprints.txt') ($compiled -join "`r`n")
    $queryArgs=@('-Duser.timezone=UTC','-cp',$classes,'NativeStageA','--queries')
    $queryText=& $java @queryArgs
    if ($LASTEXITCODE -ne 0) { $script:StageAExitCode=21; return }
    Write-StageAFile (Join-Path $output 'queries.txt') ($queryText -join "`r`n")
    $arguments=@(Get-StageAJavaArguments $classes $Settings.JdbcJar $output)
    # Inherit the verified persistent console: Java owns masked input, never PowerShell/arguments/files.
    & $java @arguments
    $childExit=$LASTEXITCODE
    Write-StageAFile (Join-Path $output 'process-status.txt') ('exit='+$childExit)
    $null=Test-StageAConfiguration $Settings
    Write-StageAFile (Join-Path $output 'preservation-after.txt') 'Twelve input hashes and fourteen migration hashes verified unchanged.'
    Write-Output ('Stage A sanitized evidence: '+$output)
    $script:StageAExitCode=Get-StageAExitCode $childExit
}
if ($MyInvocation.InvocationName -ne '.') {
    try {
        if ($Execute -and $DryRun) { Stop-StageA }
        $settings=[pscustomobject]@{ServerHost=$ServerHost;Port=$Port;ClusterIdentifier=$ClusterIdentifier;DataDirectory=$DataDirectory;Administrator=$Administrator;JavaHome=$JavaHome;JdbcJar=$JdbcJar;EvidenceRoot=$EvidenceRoot;AdministrativeDatabase=$AdministrativeDatabase;Stage=$Stage;CredentialReference=$CredentialReference;Sql=$Sql}
        if ($Execute) {
            # Console rejection occurs before creating output, compiling, or connecting.
            $script:StageAExitCode=20
            # Do not capture this function in a pipeline: the Java prompt must inherit console handles.
            Invoke-StageAOwnerAttempt $settings
            exit $script:StageAExitCode
        }
        $null=Test-StageAConfiguration $settings
        Write-Output 'NATIVE_STAGE_A_DRY_RUN_VALIDATED; connected=false; execution=false; operationalReadiness=NO_GO'
    } catch {
        Write-Output 'NATIVE_STAGE_A_REJECTED; noRetry=true; operationalReadiness=NO_GO'
        exit 20
    }
}
