# Dot-source from the separately approved disposable owner packet (Windows PowerShell 5.1).
function Get-DisposableCaseNames {
    @(
        'restartReplayPreservesOrdersFillsReceiptsCashInventoryAndReservations'
        'exceptionAfterAllStagedWritesRollsBackEveryProjectionAndJournal'
        'concurrentAdmissionCannotReserveTheSameCashTwice'
        'duplicateFillIsReceiptOnlyAndConflictingIdentityFailsWithoutChangingMoney'
        'sequenceTriggerAndImmutableEvidenceRejectDirectRewrites'
        'corruptProjectionBlocksRecoveryAndAdmissionWithoutRepair'
        'durableRiskPolicyReceiptsHaltAndRestartAreAccountScoped'
        'admissionReservationReceiptAndRiskHaltRollbackAtomicallyInPostgres'
        'v13SignalReceiptPersistsAcrossRestartAndEnforcesImmutableIdentity'
        'v13SessionProofPersistsAcrossRestartAndRollbackRetainsOriginal'
    )
}

function Assert-DisposableMavenReport([string]$Directory) {
    $class = 'com.kitehybrid.platform.NativePostgresPaperLedgerHIntegrationTest'
    $reports = @(Get-ChildItem -LiteralPath $Directory -Filter 'TEST-*.xml' -File -ErrorAction Stop)
    if ($reports.Count -ne 1 -or $reports[0].Name -cne "TEST-$class.xml" -or
        $reports[0].Length -ge 8388608) { throw 'FAILSAFE_REPORT_COUNT_OR_SIZE' }
    $settings = [Xml.XmlReaderSettings]::new()
    $settings.DtdProcessing = 'Prohibit'
    $settings.XmlResolver = $null
    $settings.MaxCharactersInDocument = 8388608
    $reader = [Xml.XmlReader]::Create($reports[0].FullName, $settings)
    try {
        $report = [Xml.XmlDocument]::new()
        $report.XmlResolver = $null
        $report.Load($reader)
    } finally { $reader.Dispose() }
    $suite = $report.DocumentElement
    if ($suite.LocalName -cne 'testsuite' -or $suite.GetAttribute('name') -cne $class -or
        $suite.GetAttribute('tests') -cne '10') { throw 'FAILSAFE_SUITE_MISMATCH' }
    foreach ($result in 'errors','failures','skipped') {
        if ($suite.GetAttribute($result) -cne '0') { throw 'FAILSAFE_CASE_NOT_PASSED' }
    }
    $expected = [Collections.Generic.HashSet[string]]::new([StringComparer]::Ordinal)
    foreach ($name in Get-DisposableCaseNames) { [void]$expected.Add($name) }
    foreach ($case in $suite.SelectNodes('testcase')) {
        if ($case.GetAttribute('classname') -cne $class -or !$expected.Remove($case.GetAttribute('name')) -or
                $case.SelectSingleNode('failure|error|skipped|flakyFailure|rerunFailure')) { throw 'FAILSAFE_CASE_MISMATCH' }
    }
    if ($expected.Count) { throw 'FAILSAFE_CASE_MISSING' }
}

function Invoke-BoundedDisposableChild {
    param([Diagnostics.ProcessStartInfo]$StartInfo, [Security.SecureString]$Credential,
          [DateTime]$DeadlineUtc, [IO.Stream]$OutputStream, [IO.Stream]$ErrorStream)
    if ($DeadlineUtc.Kind -ne 'Utc' -or $DeadlineUtc -le [DateTime]::UtcNow -or $Credential.Length -eq 0) {
        throw 'CHILD_DEADLINE_OR_CREDENTIAL'
    }
    $StartInfo.UseShellExecute = $false
    $StartInfo.CreateNoWindow = $true
    $StartInfo.RedirectStandardOutput = $true
    $StartInfo.RedirectStandardError = $true
    $StartInfo.RedirectStandardInput = $true
    $process = [Diagnostics.Process]::new()
    $process.StartInfo = $StartInfo
    $started = $false
    try {
        $secret = [Runtime.InteropServices.Marshal]::SecureStringToBSTR($Credential)
        try {
            $StartInfo.EnvironmentVariables['PAPER_FIXTURE_DB_PASSWORD'] =
                    [Runtime.InteropServices.Marshal]::PtrToStringBSTR($secret)
            $started = $process.Start()
        } finally {
            $StartInfo.EnvironmentVariables.Remove('PAPER_FIXTURE_DB_PASSWORD')
            [Runtime.InteropServices.Marshal]::ZeroFreeBSTR($secret)
        }
        if (!$started) { throw 'CHILD_START_FAILED' }
        $process.StandardInput.Close()
        $stdout = $process.StandardOutput.BaseStream.CopyToAsync($OutputStream)
        $stderr = $process.StandardError.BaseStream.CopyToAsync($ErrorStream)
        $ms = [Math]::Max(0, [Math]::Floor(($DeadlineUtc - [DateTime]::UtcNow).TotalMilliseconds))
        if (!$process.WaitForExit([int]$ms)) { throw 'CHILD_TIMEOUT' }
        $ms = [Math]::Max(0, [Math]::Floor(($DeadlineUtc - [DateTime]::UtcNow).TotalMilliseconds))
        if (![Threading.Tasks.Task]::WaitAll([Threading.Tasks.Task[]]@($stdout,$stderr), [int]$ms)) {
            throw 'CHILD_LOG_TIMEOUT'
        }
        return $process.ExitCode
    } finally {
        try {
            if ($started -and !$process.HasExited) {
                $process.Kill()
                if (!$process.WaitForExit(5000)) { throw 'CHILD_STOP_UNCONFIRMED' }
            }
        } finally { $process.Dispose() }
    }
}

function New-DisposableMavenStartInfo([string]$SystemIdentifier, [string]$Reports) {
    $repo = 'D:\Yogendra\kite-hybrid-platform'
    $jdk = 'C:\Program Files\Java\jdk-21.0.12.1'
    $maven = 'C:\Users\Chandram K\.m2\wrapper\dists\apache-maven-3.9.11\03d7e36a140982eea48e22c1dcac01d8862b2550b2939e09a0809bbc5182a5bc'
    $java = Join-Path $jdk 'bin\java.exe'
    $jar = Join-Path $maven 'boot\plexus-classworlds-2.9.0.jar'
    $conf = Join-Path $maven 'bin\m2.conf'
    $pinned = @{}
    $pinned[$java] = '5CABACD1CF1C303F0E0D06A7C2475B16F6C908EEE958AF5B8B4E5909C6500EF1'
    $pinned[$jar] = '1AD3292CD563381E3FD632F3FDED1988F9E9B2BE7A9F3DB63FF4C4CEDBA13FA5'
    $pinned[$conf] = 'E336769BF93A902BAA7A3E827BA55E4CEF7DE4AF2ED1A9541A4261094D748BA9'
    foreach ($item in $pinned.GetEnumerator()) {
        if ((Get-FileHash -LiteralPath $item.Key -Algorithm SHA256 -ErrorAction Stop).Hash -cne $item.Value) {
            throw 'MAVEN_BOOT_PIN_MISMATCH'
        }
    }
    $arguments = @('-classpath',$jar,"-Dclassworlds.conf=$conf","-Dmaven.home=$maven",
        "-Dmaven.multiModuleProjectDirectory=$repo","-Dlibrary.jansi.path=$maven\lib\jansi-native",
        'org.codehaus.plexus.classworlds.launcher.Launcher','-o','-B','-ntp','-pl','apps/trading-core',
        '-Pintegration','-DskipUnitTests=true','-DforkCount=0','-Dmaven.compiler.fork=false',
        '-Dpaper.native.integration.approval=PHASE-14.60H-NATIVE-PAPER-DB-01',
        "-Dpaper.native.expected-system-identifier=$SystemIdentifier","-DpaperIntegrationReportsDirectory=$Reports",
        '-Dit.test=NativePostgresPaperLedgerHIntegrationTest','-DenablePropertiesElement=false',
        'test-compile','compiler:testCompile@compile-integration-tests',
        'org.apache.maven.plugins:maven-failsafe-plugin:3.5.4:integration-test',
        'org.apache.maven.plugins:maven-failsafe-plugin:3.5.4:verify')
    $info = [Diagnostics.ProcessStartInfo]::new()
    $info.FileName = $java
    $info.Arguments = ($arguments | ForEach-Object { '"' + $_ + '"' }) -join ' '
    $info.WorkingDirectory = $repo
    $info.UseShellExecute = $false
    $info.EnvironmentVariables.Clear()
    foreach ($name in 'SystemRoot','WINDIR','COMSPEC','USERPROFILE','LOCALAPPDATA','APPDATA','TEMP','TMP','HOMEDRIVE','HOMEPATH','NUMBER_OF_PROCESSORS','PROCESSOR_ARCHITECTURE','OS','PATHEXT') {
        $value = [Environment]::GetEnvironmentVariable($name)
        if ($value) { $info.EnvironmentVariables[$name] = $value }
    }
    $info.EnvironmentVariables['JAVA_HOME'] = $jdk
    $info.EnvironmentVariables['Path'] = "$jdk\bin;$env:SystemRoot\System32"
    return $info
}

function Invoke-DisposableMaven {
    param([Security.SecureString]$Credential, [string]$SystemIdentifier, [DateTime]$DeadlineUtc, [string]$Approval)
    $ErrorActionPreference = 'Stop'
    if ($Approval -cne 'PHASE-14.60H-NATIVE-PAPER-DB-01' -or $SystemIdentifier -cnotmatch '^\d{15,20}$' -or
        $SystemIdentifier -in '7703302551191064340','7713151317417665228') { throw 'DISPOSABLE_BINDING_REJECTED' }
    if ($DeadlineUtc.Kind -ne 'Utc' -or $DeadlineUtc -le [DateTime]::UtcNow) { throw 'MAVEN_DEADLINE_EXPIRED' }
    $deadline = [DateTime]::UtcNow.AddMinutes(20)
    if ($DeadlineUtc -lt $deadline) { $deadline = $DeadlineUtc }
    $evidence = 'C:\Users\Chandram K\AppData\Local\KitePaperIntegration-14.60h-01\evidence'
    NoReparse $evidence
    PrivateAcl (Get-Acl -LiteralPath $evidence) $true
    if (!(Test-Path -LiteralPath (Join-Path $evidence 'protected-before.json') -PathType Leaf) -or
        (Test-Path -LiteralPath (Join-Path $evidence 'initdb.pw'))) { throw 'MAVEN_EVIDENCE_OR_LEASE_REJECTED' }
    $reports = Join-Path $evidence 'failsafe-reports'
    $info = New-DisposableMavenStartInfo $SystemIdentifier $reports
    NewPrivateDirectory $reports
    $out = NewPrivateFile (Join-Path $evidence 'maven.stdout.log')
    try {
        $err = NewPrivateFile (Join-Path $evidence 'maven.stderr.log')
        try { $code = Invoke-BoundedDisposableChild $info $Credential $deadline $out $err }
        finally { $err.Dispose() }
    } finally { $out.Dispose() }
    if ($code -ne 0) { throw 'MAVEN_RESULT_REJECTED' }
    Assert-DisposableMavenReport $reports
    return [pscustomobject]@{ MavenExit = $code; Passed = 10; SelectedClass = 'NativePostgresPaperLedgerHIntegrationTest' }
}
