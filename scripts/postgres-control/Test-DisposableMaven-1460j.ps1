# Inert regression: synthetic report and child process only.
$ErrorActionPreference = 'Stop'
. (Join-Path $PSScriptRoot 'Invoke-DisposableMaven-1460j.ps1')
function ExpectRejected([scriptblock]$Action,[string]$Code) {
    try { & $Action } catch {
        if ($_.Exception.Message -eq $Code) { return }
        throw
    }
    throw "Expected rejection $Code"
}
$credential = ConvertTo-SecureString 'temporary-synthetic-fixture' -AsPlainText -Force
$class = 'com.kitehybrid.platform.NativePostgresPaperLedgerHIntegrationTest'
$temp = Join-Path ([IO.Path]::GetTempPath()) ('paper-maven-inert-' + [Guid]::NewGuid().ToString('N'))
[void][IO.Directory]::CreateDirectory($temp)
$report = Join-Path $temp "TEST-$class.xml"
$out = [IO.MemoryStream]::new()
$err = [IO.MemoryStream]::new()
try {
    [xml]$xml = "<testsuite name='$class' tests='10' errors='0' skipped='0' failures='0'/>"
    foreach ($name in Get-DisposableCaseNames) {
        $case = $xml.CreateElement('testcase')
        $case.SetAttribute('name',$name)
        $case.SetAttribute('classname',$class)
        [void]$xml.DocumentElement.AppendChild($case)
    }
    $xml.Save($report)
    Assert-DisposableMavenReport $temp
    $cases = $xml.SelectNodes('/testsuite/testcase')
    $cases[0].SetAttribute('name',$cases[1].GetAttribute('name'))
    $xml.Save($report)
    ExpectRejected { Assert-DisposableMavenReport $temp } 'FAILSAFE_CASE_MISMATCH'
    $cases[0].SetAttribute('name',(Get-DisposableCaseNames)[0])
    [void]$cases[1].AppendChild($xml.CreateElement('skipped'))
    $xml.Save($report)
    ExpectRejected { Assert-DisposableMavenReport $temp } 'FAILSAFE_CASE_MISMATCH'
    $info = [Diagnostics.ProcessStartInfo]::new()
    $info.FileName = (Join-Path $PSHOME 'powershell.exe')
    $info.Arguments = '-NoProfile -NonInteractive -Command "if($env:PAPER_FIXTURE_DB_PASSWORD -ceq ''temporary-synthetic-fixture''){[Console]::Out.Write(''ok'');[Console]::Error.Write(''test'');exit 0};exit 9"'
    $code = Invoke-BoundedDisposableChild $info $credential ([DateTime]::UtcNow.AddSeconds(30)) $out $err
    if ($code -ne 0 -or [Text.Encoding]::ASCII.GetString($out.ToArray()) -cne 'ok' -or
        [Text.Encoding]::ASCII.GetString($err.ToArray()) -cne 'test' -or
        $info.EnvironmentVariables.ContainsKey('PAPER_FIXTURE_DB_PASSWORD')) { throw 'INERT_CHILD_FAILURE' }
    $info.Arguments = '-NoProfile -NonInteractive -Command "Start-Sleep -Seconds 30"'
    ExpectRejected { Invoke-BoundedDisposableChild $info $credential ([DateTime]::UtcNow.AddMilliseconds(500)) $out $err } 'CHILD_TIMEOUT'
    if ($info.EnvironmentVariables.ContainsKey('PAPER_FIXTURE_DB_PASSWORD')) { throw 'INERT_TIMEOUT_ENV' }
    $actual = New-DisposableMavenStartInfo '1234567890123456789' $temp
    if ($actual.Arguments -notmatch '"-o"' -or $actual.Arguments -notmatch '"-DforkCount=0"' -or
        $actual.Arguments -notmatch '"-Dit.test=NativePostgresPaperLedgerHIntegrationTest"' -or
        $actual.EnvironmentVariables.ContainsKey('JAVA_TOOL_OPTIONS')) { throw 'MAVEN_INVOCATION_REJECTED' }
    # Keep the exact JVM/classworlds bootstrap. Replace every Maven goal with its version-only option.
    $split = $actual.Arguments.IndexOf(' "-o"',[StringComparison]::Ordinal)
    $actual.Arguments = $actual.Arguments.Substring(0,$split) + ' "--version"'
    $out.SetLength(0); $err.SetLength(0)
    $code = Invoke-BoundedDisposableChild $actual $credential ([DateTime]::UtcNow.AddSeconds(30)) $out $err
    if ($code -ne 0 -or [Text.Encoding]::UTF8.GetString($out.ToArray()) -notmatch 'Apache Maven 3\.9\.11') {
        throw 'OFFLINE_MAVEN_BOOT_REJECTED'
    }
    'PASS: pinned Maven boot, owned-child credential and log drain, timeout, ten-case report, duplicate and skip rejection'
} finally {
    $credential.Dispose()
    $out.Dispose()
    $err.Dispose()
    if (Test-Path -LiteralPath $report -PathType Leaf) { [IO.File]::Delete($report) }
    [IO.Directory]::Delete($temp)
}
