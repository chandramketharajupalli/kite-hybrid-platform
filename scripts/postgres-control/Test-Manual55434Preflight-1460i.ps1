# Read-only Phase I manual preflight. No process startup, SQL, evidence writes or credentials.
$ErrorActionPreference = 'Stop'
Set-StrictMode -Version Latest
$owner = [Security.Principal.SecurityIdentifier]::new('S-1-5-21-3594510421-3482233528-791799643-1001')
$system = [Security.Principal.SecurityIdentifier]::new('S-1-5-18')
$package = 'C:\Users\Chandram K\AppData\Local\KitePostgresStartup-14.60c-01'
$runner = Join-Path $package 'Invoke-ControlledPostgres.ps1'
$initializer = 'C:\Users\Chandram K\AppData\Local\KiteSourcePreservation-14.60b-01\ignored\local-initialization-14.59rb\Initialize-FreshLocalCluster.ps1'
$repo = 'D:\Yogendra\kite-hybrid-platform'
$pgBin = 'C:\Program Files\PostgreSQL\18\bin'
$pgData = 'C:\Users\Chandram K\AppData\Local\KiteLocalDevelopment\postgres18-55434\data'
$cluster = [IO.Path]::GetDirectoryName($pgData)
$pgEvidence = Join-Path $cluster 'evidence\phase-14.60i-manual-01'
$manifest = Join-Path $repo 'apps\trading-core\target\local-initialization-14.59rb-recovery-execution\final-fingerprints.csv'
$support = Join-Path $repo 'apps\trading-core\target\local-initialization-14.59rb\support-comparison.csv'
$zip = 'C:\Users\Chandram K\AppData\Local\KitePostgresReference-14.58\postgresql-18.6-5-windows-x64-binaries.zip'
$utf8 = [Text.UTF8Encoding]::new($false)
$held = [Collections.Generic.List[IDisposable]]::new()
$Execute = $false; $PreflightOnly = $true; $ExecutionApprovalId = ''
$ApprovedRunnerSHA256 = 'BE619378DA069D83FF59F4899834FA9DCBAA16315F7AEAE48D6E5712D42E0A65'
function GetPinnedAst([string]$path, [string]$hash) {
    if ((Get-FileHash -LiteralPath $path -Algorithm SHA256).Hash -cne $hash) { throw 'SOURCE_PIN_MISMATCH' }
    $tokens=$null; $errors=$null
    $ast=[Management.Automation.Language.Parser]::ParseFile($path,[ref]$tokens,[ref]$errors)
    if (@($errors).Count) { throw 'SOURCE_PARSE_REJECTED' }
    return $ast
}
function FunctionText($ast,[string]$name) {
    $items=@($ast.FindAll({param($n) $n -is [Management.Automation.Language.FunctionDefinitionAst] -and $n.Name -ceq $name},$true))
    if ($items.Count -ne 1) { throw 'FUNCTION_SHAPE_REJECTED' }
    return $items[0].Extent.Text
}
try {
    $helperAst=GetPinnedAst $initializer 'B9157EF47F699D87930C6C75AF4F9F82155055C1049DCE8F1E42F2380FBEF1BF'
    foreach ($name in @('NoReparse','PrivateAcl')) { . ([scriptblock]::Create((FunctionText $helperAst $name))) }
    $runnerAst=GetPinnedAst $runner $ApprovedRunnerSHA256
    foreach ($name in @('HashBytes','Pin','AssertPrivate','HistoricalState')) { . ([scriptblock]::Create((FunctionText $runnerAst $name))) }
    $module=Join-Path $package 'NativeClient.psm1'
    if ((Get-FileHash -LiteralPath $module -Algorithm SHA256).Hash -cne '49FB440A88EA5A43FB88FFAE461C9552739800CE53245FF63C73E1D50D281B19') { throw 'MODULE_PIN_MISMATCH' }
    Import-Module $module -Force
    $source=FunctionText $runnerAst 'ValidatePreflight'
    if (-not $source.Contains('$PSScriptRoot') -or -not $source.Contains('$PSCommandPath')) { throw 'FUNCTION_SHAPE_REJECTED' }
    $source=$source.Replace('$PSScriptRoot','$package').Replace('$PSCommandPath','$runner')
    . ([scriptblock]::Create($source))
    $before=ValidatePreflight
    $digest=HashBytes ($utf8.GetBytes($before))
    Write-Output "MANUAL_55434_PREFLIGHT_PASS protected_snapshot_sha256=$digest startup_count=0"
} catch {
    $code=if ($_.Exception.Message -cmatch '^[A-Z][A-Z0-9_]{2,100}$') {$_.Exception.Message} else {'PREFLIGHT_EXCEPTION'}
    Write-Output "MANUAL_55434_PREFLIGHT_FAIL code=$code startup_count=0"
    exit 1
} finally { foreach ($item in $held) { try { $item.Dispose() } catch {} } }
