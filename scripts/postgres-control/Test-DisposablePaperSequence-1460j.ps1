# Runs the production one-shot sequence against local fixture functions. No native process or SQL.
$ErrorActionPreference='Stop'
Set-StrictMode -Version Latest
$source=Join-Path $PSScriptRoot 'Invoke-DisposablePaperIntegration-1460j.ps1'
$tokens=$null; $errors=$null
$ast=[Management.Automation.Language.Parser]::ParseFile($source,[ref]$tokens,[ref]$errors)
if (@($errors).Count) { throw 'SOURCE_SYNTAX_ERROR' }
$function=@($ast.FindAll({param($node) $node -is [Management.Automation.Language.FunctionDefinitionAst] -and $node.Name -ceq 'Invoke-OneDisposableRun'},$true))
if ($function.Count -ne 1) { throw 'SOURCE_SHAPE_ERROR' }
. ([scriptblock]::Create($function[0].Extent.Text))
function Save-Protection([string]$phase) {
    $calls.Add($phase)
    if ($scenario -ceq $phase) { throw 'FIXTURE_SNAPSHOT_FAILED' }
}
function Initialize-DisposableCredential([string]$Approval,[ref]$CredentialResult,[datetime]$DeadlineUtc) {
    $calls.Add('Init')
    if ($scenario -ceq 'Init') { throw 'FIXTURE_INIT_FAILED' }
    $CredentialResult.Value=[Security.SecureString]::new()
}
function Read-StoppedIdentity { '1234567890123456789' }
function WritePrivate([string]$path,[byte[]]$bytes) {}
function Start-Target { $calls.Add('Start'); if ($scenario -ceq 'Start') { throw 'FIXTURE_START_FAILED' } }
function Get-RetainedServer([datetime]$startUtc) {
    $calls.Add('Identify')
    if ($scenario -ceq 'Identify') { throw 'FIXTURE_IDENTITY_FAILED' }
    # A disposable handle with no operating-system process behind it.
    return [IO.MemoryStream]::new()
}
function Invoke-DisposableMaven($Credential,$SystemIdentifier,$DeadlineUtc,$Approval) {
    $calls.Add('Test')
    if ($scenario -ceq 'Test') { throw 'FIXTURE_TEST_FAILED' }
    return @{ Cases=10 }
}
function Stop-Target($startUtc,$retained,$systemIdentifier) {
    $calls.Add('Stop')
    if ($scenario -ceq 'Stop') { throw 'FIXTURE_STOP_FAILED' }
}
function Save-RunResult($result) { $calls.Add('Result'); $script:observed=$result }

$evidence=Join-Path ([IO.Path]::GetTempPath()) ('native-sequence-fixture-'+[guid]::NewGuid().ToString('N'))
$data=$evidence
$control=Join-Path $data 'global/pg_control'
$leaseFile=Join-Path $evidence 'initdb.pw'
$Approval='inert'
$deadline=[datetime]::UtcNow.AddMinutes(30)
[void][IO.Directory]::CreateDirectory((Join-Path $data 'global'))
[IO.File]::WriteAllText($control,'inert-control')
try {
    $expected=[ordered]@{
        Success = 'Before Init Start Identify Test Stop After Result'
        Before = 'Before Result'
        Init = 'Before Init After Result'
        Start = 'Before Init Start Identify Stop After Result'
        Identify = 'Before Init Start Identify Identify After Result'
        Test = 'Before Init Start Identify Test Stop After Result'
        Stop = 'Before Init Start Identify Test Stop After Result'
        After = 'Before Init Start Identify Test Stop After Result'
    }
    foreach ($scenario in $expected.Keys) {
        $calls=[Collections.Generic.List[string]]::new()
        $script:observed=$null
        $ok=$true
        try { $null=Invoke-OneDisposableRun } catch { $ok=$false }
        if (($calls -join ' ') -cne $expected[$scenario] -or !$script:observed -or
            $ok -ne ($scenario -ceq 'Success') -or ($script:observed.Failures.Count -eq 0) -ne $ok) {
            throw ("FIXTURE_FAILED " + $scenario + " " + ($calls -join ' '))
        }
    }
    Write-Output 'DISPOSABLE_SEQUENCE_FIXTURES_PASS (8 outcomes)'
} finally {
    [IO.File]::Delete($control)
    [IO.Directory]::Delete((Join-Path $data 'global'))
    [IO.Directory]::Delete($evidence)
}
