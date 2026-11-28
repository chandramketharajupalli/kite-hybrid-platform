[CmdletBinding()]
param(
    [Parameter(Mandatory=$true)][ValidateSet('Before','After')][string]$Stage,
    [Parameter(Mandatory=$true)][string]$Approval
)
# This is only a snapshot component; it cannot start, stop or connect to a database.
# Do not use the approval reference until the complete disposable packet is approved.
$ErrorActionPreference='Stop'
function SaveProtectedSnapshot([string]$which,[string]$directory,[scriptblock]$capture,[scriptblock]$write,[scriptblock]$validate) {
    $before=Join-Path $directory 'protected-before.json'
    $after=Join-Path $directory 'protected-after.json'
    $result=Join-Path $directory 'protected-comparison.json'
    & $validate $directory
    if ($which -ceq 'Before') {
        if ((Test-Path -LiteralPath $before) -or (Test-Path -LiteralPath $after) -or (Test-Path -LiteralPath $result)) { throw 'SNAPSHOT_ALREADY_EXISTS' }
        $snapshot=& $capture
        & $write $before $snapshot
        return 'PROTECTED_BEFORE_PERSISTED'
    }
    if ($which -cne 'After' -or -not (Test-Path -LiteralPath $before) -or (Test-Path -LiteralPath $after) -or (Test-Path -LiteralPath $result)) { throw 'SNAPSHOT_SEQUENCE_REJECTED' }
    try {
        & $validate $before
        $snapshot=& $capture
        & $write $after $snapshot
        $equal=([IO.File]::ReadAllText($before,[Text.UTF8Encoding]::new($false)) -ceq $snapshot)
        $status=if($equal){'UNCHANGED'}else{'CHANGED'}
        & $write $result (@{status=$status}|ConvertTo-Json -Compress)
        if (-not $equal) { throw 'PROTECTED_SNAPSHOT_CHANGED' }
        return 'PROTECTED_SNAPSHOT_UNCHANGED'
    } catch {
        if (-not (Test-Path -LiteralPath $result)) {
            try { & $write $result '{"status":"UNAVAILABLE"}' } catch { Write-Output 'COMPARISON_EVIDENCE_UNAVAILABLE' }
        }
        throw
    }
}
if ($Approval -cne 'PHASE-14.60H-NATIVE-PAPER-DB-01') { throw 'EXACT_APPROVAL_REQUIRED' }
$owner=[Security.Principal.SecurityIdentifier]::new('S-1-5-21-3594510421-3482233528-791799643-1001')
$system=[Security.Principal.SecurityIdentifier]::new('S-1-5-18')
$identity=[Security.Principal.WindowsIdentity]::GetCurrent()
if ($identity.User.Value -cne $owner.Value -or ([Security.Principal.WindowsPrincipal]$identity).IsInRole([Security.Principal.WindowsBuiltInRole]::Administrator)) { throw 'OWNER_OR_ELEVATION_REJECTED' }
$utf8=[Text.UTF8Encoding]::new($false)
$package='C:\Users\Chandram K\AppData\Local\KitePostgresStartup-14.60c-01'
$runner=Join-Path $package 'Invoke-ControlledPostgres.ps1'
$initializer='C:\Users\Chandram K\AppData\Local\KiteSourcePreservation-14.60b-01\ignored\local-initialization-14.59rb\Initialize-FreshLocalCluster.ps1'
function LoadPinnedAst([string]$path,[string]$hash) {
    if ((Get-FileHash -LiteralPath $path -Algorithm SHA256).Hash -cne $hash) { throw 'SOURCE_PIN_MISMATCH' }
    $tokens=$null;$errors=$null;$ast=[Management.Automation.Language.Parser]::ParseFile($path,[ref]$tokens,[ref]$errors)
    if (@($errors).Count) { throw 'SOURCE_PARSE_REJECTED' }; return $ast
}
function LoadFunction($ast,[string]$name) {
    $items=@($ast.FindAll({param($n) $n -is [Management.Automation.Language.FunctionDefinitionAst] -and $n.Name -ceq $name},$true))
    if ($items.Count -ne 1) { throw 'FUNCTION_SHAPE_REJECTED' }; return $items[0].Extent.Text
}
$helperAst=LoadPinnedAst $initializer 'B9157EF47F699D87930C6C75AF4F9F82155055C1049DCE8F1E42F2380FBEF1BF'
foreach ($name in @('NoReparse','PrivateAcl','NewPrivateFile','WritePrivate')) { . ([scriptblock]::Create((LoadFunction $helperAst $name))) }
$runnerAst=LoadPinnedAst $runner 'BE619378DA069D83FF59F4899834FA9DCBAA16315F7AEAE48D6E5712D42E0A65'
foreach ($name in @('HashBytes','AssertPrivate','HistoricalState')) { . ([scriptblock]::Create((LoadFunction $runnerAst $name))) }
$destination='C:\Users\Chandram K\AppData\Local\KitePaperIntegration-14.60h-01\evidence'
SaveProtectedSnapshot $Stage $destination { HistoricalState } { param($path,$text) WritePrivate $path ($utf8.GetBytes($text)) } { param($path) AssertPrivate $path }
