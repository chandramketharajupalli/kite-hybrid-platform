param(
    [Parameter(Mandatory=$true)][ValidateSet('N09-SUITE-WINDOWS-CI-01')][string]$Approval,
    [Parameter(Mandatory=$true)][ValidatePattern('^[A-F0-9]{64}$')][string]$ManifestSha256,
    [Parameter(Mandatory=$true)][ValidatePattern('^[A-Fa-f0-9]{40}$')][string]$ExpectedCommit
)
Set-StrictMode -Version 3
$ErrorActionPreference='Stop'
# This is a proposed NEW CI route. Context variables are safety checks, not
# execution authority. Publication, host and one suite execution need owner approval.
$stage='CI_CONTEXT';$outcome='FAIL';$code='SUITE_CI_STAGE_FAILED';$parserCode='NOT_RUN'
$run=$null;$evidence=$null;$outputPrivate=$false;$ci=$null;$toolchain=$null
$builtHash='';$entryVerified=$false;$passed=0;$compilerAttempts=0;$suiteAttempts=0
$children=[Collections.Generic.List[object]]::new()
$held=[Collections.Generic.List[IDisposable]]::new()
$profile=$null
$queueEvidence='SOURCE_REVIEW_AND_PINNED_ENTRYPOINT_NOT_INSTRUMENTATION'
function Assert-Ci([bool]$Condition) { if(-not $Condition){throw 'SUITE_CI_GATE'} }
function Read-CiEnvironment([string]$Name) { [Environment]::GetEnvironmentVariable($Name) }
function Open-CiFile([string]$Path,[string]$ExpectedHash='') {
    $item=Get-Item -LiteralPath $Path -ErrorAction Stop
    Assert-Ci (-not $item.PSIsContainer -and ($item.Attributes -band [IO.FileAttributes]::ReparsePoint) -eq 0)
    $stream=[IO.File]::Open($Path,[IO.FileMode]::Open,[IO.FileAccess]::Read,[IO.FileShare]::Read)
    $held.Add($stream)
    $sha=[Security.Cryptography.SHA256]::Create()
    try{$hash=[Convert]::ToHexString($sha.ComputeHash($stream))}finally{$sha.Dispose();$stream.Position=0}
    if($ExpectedHash -cne ''){Assert-Ci ($hash -ceq $ExpectedHash)}
    [pscustomobject]@{Stream=$stream;SHA256=$hash;Length=$stream.Length;Name=$item.Name}
}
function Read-CiVersion([string]$Path) {
    $version=(Get-Item -LiteralPath $Path).VersionInfo.FileVersion
    Assert-Ci ($version -is [string] -and $version -cmatch '^[0-9A-Za-z ._()+:-]{1,128}$')
    $version
}
function Assert-PrivateCiDirectory([string]$Path,[string]$Owner,[bool]$ProtectedRoot) {
    $acl=Get-Acl -LiteralPath $Path
    $rules=@($acl.GetAccessRules($true,$true,[Security.Principal.SecurityIdentifier]))
    Assert-Ci ($acl.GetOwner([Security.Principal.SecurityIdentifier]).Value -ceq $Owner -and $rules.Count -eq 2)
    if($ProtectedRoot){Assert-Ci $acl.AreAccessRulesProtected}
    foreach($rule in $rules){
        Assert-Ci ($rule.IdentityReference.Value -cin @($Owner,'S-1-5-18') -and $rule.AccessControlType -eq 'Allow' -and [int]$rule.FileSystemRights -eq 2032127 -and [int]$rule.InheritanceFlags -eq 3 -and [int]$rule.PropagationFlags -eq 0)
        if($ProtectedRoot){Assert-Ci (-not $rule.IsInherited)}
    }
}
function Invoke-CiOwnedChild([string]$Kind,[string]$File,[string[]]$Arguments,[int]$OutCap,[int]$ErrCap) {
    $process=[Diagnostics.Process]::new()
    $started=$false;$identity=$null;$handle=$null;$stopped=$false;$timeout=$false
    $exit=$null;$capture=$false;$stdoutText='';$outCount=0;$errCount=0;$failure='NONE';$phase='START'
    try{
        $info=[Diagnostics.ProcessStartInfo]::new()
        $info.FileName=$File;$info.WorkingDirectory=$PSScriptRoot
        $info.UseShellExecute=$false;$info.CreateNoWindow=$true
        $info.RedirectStandardInput=$true;$info.RedirectStandardOutput=$true;$info.RedirectStandardError=$true
        $info.StandardOutputEncoding=[Text.UTF8Encoding]::new($false)
        $info.StandardErrorEncoding=[Text.UTF8Encoding]::new($false)
        foreach($argument in $Arguments){$info.ArgumentList.Add($argument)}
        # No GITHUB/ACTIONS token, credentials, profiler or startup-hook variables
        # are inherited by compiler or test. This changes only these child processes.
        $info.Environment.Clear()
        $info.Environment.Add('SystemRoot','C:\Windows');$info.Environment.Add('WINDIR','C:\Windows')
        $info.Environment.Add('PATH','C:\Windows\System32;C:\Windows\Microsoft.NET\Framework64\v4.0.30319')
        $info.Environment.Add('TEMP',(Join-Path $run 'temp'));$info.Environment.Add('TMP',(Join-Path $run 'temp'))
        $info.Environment.Add('VSLANG','1033');$info.Environment.Add('DOTNET_EnableDiagnostics','0')
        $process.StartInfo=$info
        $clock=[Diagnostics.Stopwatch]::StartNew()
        if(-not $process.Start()){throw 'CHILD_START'}
        $started=$true;$phase='IDENTITY';$handle=$process.SafeHandle
        $identity=[ordered]@{PID=$process.Id;StartTicks=[string]$process.StartTime.ToUniversalTime().Ticks}
        $process.StandardInput.Close()
        $outBuffer=[char[]]::new($OutCap+1);$errBuffer=[char[]]::new($ErrCap+1)
        $stdout=$process.StandardOutput.ReadBlockAsync($outBuffer,0,$outBuffer.Length)
        $stderr=$process.StandardError.ReadBlockAsync($errBuffer,0,$errBuffer.Length)
        $phase='DEADLINE';$remaining=60000-$clock.ElapsedMilliseconds
        if($remaining -le 0 -or -not $process.WaitForExit([int]$remaining)){$timeout=$true;throw 'CHILD_DEADLINE'}
        $phase='DRAIN'
        if(-not $stdout.Wait(1000) -or -not $stderr.Wait(1000)){throw 'DRAIN_DEADLINE'}
        $exit=$process.ExitCode;$outCount=[int]$stdout.Result;$errCount=[int]$stderr.Result
        if($outCount -gt $OutCap -or $errCount -gt $ErrCap){throw 'OUTPUT_LIMIT'}
        $stdoutText=[string]::new($outBuffer,0,$outCount)
        $capture=$true;$phase='COMPLETE'
    }catch{$failure='OWNED_CHILD_STAGE_FAILED';$stdoutText='';$capture=$false}
    finally{
        if($started){
            try{
                if(-not $process.HasExited){
                    if($null -ne $handle -and ($handle.IsClosed -or $handle.IsInvalid -or -not [object]::ReferenceEquals($handle,$process.SafeHandle))){throw 'HANDLE_GATE'}
                    if($null -ne $identity -and ($process.Id -ne $identity.PID -or [string]$process.StartTime.ToUniversalTime().Ticks -cne $identity.StartTicks)){throw 'IDENTITY_GATE'}
                    # Only the original Process object created above; no PID lookup,
                    # attachment, alternate host or unrelated process termination.
                    $process.Kill();$null=$process.WaitForExit(5000)
                }
                $stopped=$process.HasExited
            }catch{$failure='OWNED_CHILD_STOP_UNVERIFIED';$stopped=$false;$capture=$false;$stdoutText=''}
        }
        $process.Dispose()
    }
    if($started -and -not $stopped){$failure='OWNED_CHILD_STOP_UNVERIFIED';$capture=$false;$stdoutText=''}
    [pscustomobject]@{Kind=$Kind;Stage=$phase;Started=$started;Identity=$identity;ExitCode=$exit;Stopped=$stopped;TimedOut=$timeout;CaptureComplete=$capture;Code=$failure;StdoutCharacters=[int]$outCount;StderrCharacters=[int]$errCount;PrivateStdout=$stdoutText}
}
function Assert-CiBuiltEntryPoint($Image) {
    $Image.Stream.Position=0
    Assert-Ci ($Image.Length -ge 1 -and $Image.Length -le 1048576)
    $pe=[System.Reflection.PortableExecutable.PEReader]::new($Image.Stream,[System.Reflection.PortableExecutable.PEStreamOptions]::LeaveOpen)
    $held.Add($pe)
    $headers=$pe.PEHeaders
    Assert-Ci ($pe.HasMetadata -and -not $pe.IsLoadedImage -and $null -ne $headers.CorHeader -and $null -ne $headers.PEHeader -and $headers.CoffHeader.Machine -eq [System.Reflection.PortableExecutable.Machine]::Amd64)
    $flags=[int]$headers.CorHeader.Flags
    Assert-Ci (($flags -band 1) -ne 0 -and ($flags -band 24) -eq 0)
    foreach($directory in @($headers.PEHeader.CertificateTableDirectory,$headers.PEHeader.DebugTableDirectory,$headers.CorHeader.StrongNameSignatureDirectory,$headers.CorHeader.ManagedNativeHeaderDirectory)){
        Assert-Ci ($directory.RelativeVirtualAddress -eq 0 -and $directory.Size -eq 0)
    }
    $reader=[System.Reflection.Metadata.PEReaderExtensions]::GetMetadataReader($pe)
    Assert-Ci ($reader.IsAssembly -and $reader.MethodDefinitions.Count -le 4096 -and $reader.TypeDefinitions.Count -le 1024)
    $module=$reader.GetModuleDefinition();$assembly=$reader.GetAssemblyDefinition()
    Assert-Ci ($reader.GetString($module.Name) -ceq 'QueueProbeOfflineTests.v3.exe' -and $reader.GetString($assembly.Name) -ceq 'QueueProbeOfflineTests.v3')
    $token=$headers.CorHeader.EntryPointTokenOrRelativeVirtualAddress;$row=$token -band 0x00FFFFFF
    Assert-Ci (($token -band 0xFF000000) -eq 0x06000000 -and $row -gt 0 -and $row -le $reader.MethodDefinitions.Count)
    $method=$reader.GetMethodDefinition([System.Reflection.Metadata.Ecma335.MetadataTokens]::MethodDefinitionHandle($row))
    $type=$reader.GetTypeDefinition($method.GetDeclaringType())
    Assert-Ci ($reader.GetString($type.Namespace) -ceq 'KiteQueueMetadata' -and $reader.GetString($type.Name) -ceq 'QueueOfflineTests' -and $reader.GetString($method.Name) -ceq 'Main')
    Assert-Ci (([int]$method.Attributes -band 16) -ne 0 -and ([int]$method.Attributes -band 9216) -eq 0 -and ([int]$method.ImplAttributes -band 7) -eq 0 -and $method.RelativeVirtualAddress -gt 0)
    $signature=$reader.GetBlobBytes($method.Signature)
    Assert-Ci ($signature.Length -eq 3 -and $signature[0] -eq 0 -and $signature[1] -eq 0 -and $signature[2] -eq 8)
    $imports=[Collections.Generic.HashSet[string]]::new([StringComparer]::Ordinal)
    foreach($handle in $reader.MethodDefinitions){
        $definition=$reader.GetMethodDefinition($handle)
        if(([int]$definition.Attributes -band 8192) -eq 0){continue}
        $import=$definition.GetImport()
        Assert-Ci (-not $import.Name.IsNil -and -not $import.Module.IsNil)
        $name=$reader.GetString($import.Name)
        Assert-Ci ($reader.GetString($reader.GetModuleReference($import.Module).Name) -ceq 'kernel32.dll' -and $name -cin @('GetStdHandle','GetFileType','GetConsoleMode','GetNumberOfConsoleInputEvents','PeekConsoleInputW') -and $imports.Add($name))
    }
    Assert-Ci ($imports.Count -eq 5)
}
try{
    # No process or output write can occur before all required CI context gates.
    Assert-Ci ((Read-CiEnvironment 'GITHUB_ACTIONS') -ceq 'true')
    Assert-Ci ((Read-CiEnvironment 'GITHUB_EVENT_NAME') -ceq 'workflow_dispatch')
    Assert-Ci ((Read-CiEnvironment 'GITHUB_REPOSITORY') -ceq 'chandramketharajupalli/kite-hybrid-platform')
    Assert-Ci ((Read-CiEnvironment 'GITHUB_REF') -ceq 'refs/heads/develop')
    Assert-Ci ([string]::Equals((Read-CiEnvironment 'GITHUB_SHA'),$ExpectedCommit,[StringComparison]::OrdinalIgnoreCase))
    Assert-Ci ((Read-CiEnvironment 'RUNNER_OS') -ceq 'Windows' -and (Read-CiEnvironment 'RUNNER_ARCH') -ceq 'X64' -and (Read-CiEnvironment 'RUNNER_ENVIRONMENT') -ceq 'github-hosted')
    Assert-Ci ((Read-CiEnvironment 'GITHUB_RUN_ATTEMPT') -ceq '1')
    Assert-Ci ($PSVersionTable.PSEdition -ceq 'Core' -and $PSVersionTable.PSVersion.Major -ge 7 -and $ExecutionContext.SessionState.LanguageMode -eq 'FullLanguage' -and [Environment]::Is64BitProcess -and [BitConverter]::IsLittleEndian)
    $runId=Read-CiEnvironment 'GITHUB_RUN_ID';$imageOS=Read-CiEnvironment 'ImageOS';$imageVersion=Read-CiEnvironment 'ImageVersion'
    Assert-Ci ($runId -is [string] -and $runId -cmatch '^[0-9]{1,20}$')
    Assert-Ci ($imageOS -is [string] -and $imageOS -cmatch '^[A-Za-z0-9._-]{1,64}$' -and $imageVersion -is [string] -and $imageVersion -cmatch '^[A-Za-z0-9._-]{1,64}$')
    $ci=[ordered]@{Repository='chandramketharajupalli/kite-hybrid-platform';Ref='refs/heads/develop';Commit=$ExpectedCommit.ToLowerInvariant();RunId=$runId;RunAttempt=1;RunnerEnvironment='github-hosted';RunnerOS='Windows';RunnerArch='X64';ImageOS=$imageOS;ImageVersion=$imageVersion;PowerShellVersion=[string]$PSVersionTable.PSVersion}
    $stage='MANIFEST'
    $profileFile=Open-CiFile (Join-Path $PSScriptRoot 'suite-ci-profile.json') $ManifestSha256
    Assert-Ci ($profileFile.Length -gt 0 -and $profileFile.Length -le 65536)
    $profile=Get-Content -LiteralPath (Join-Path $PSScriptRoot 'suite-ci-profile.json') -Raw|ConvertFrom-Json -NoEnumerate
    Assert-Ci ($profile -is [pscustomobject] -and $profile -isnot [array])
    Assert-Ci ($profile.Format -ceq 'N09.SuiteCi.Profile.v1' -and $profile.ApprovalIdentifier -ceq $Approval -and $profile.Repository -ceq 'chandramketharajupalli/kite-hybrid-platform' -and $profile.ExpectedRef -ceq 'refs/heads/develop')
    Assert-Ci ($profile.CaseCount -eq 19 -and $profile.ProgramMain -ceq 'KiteQueueMetadata.QueueOfflineTests' -and $profile.OutputBasename -ceq 'QueueProbeOfflineTests.v3.exe' -and $profile.CompilerPath -ceq 'C:\Windows\Microsoft.NET\Framework64\v4.0.30319\csc.exe')
    Assert-Ci ($profile.Intent -ceq 'PROPOSED_NEW_ROUTE_OWNER_APPROVAL_REQUIRED')
    $stage='OUTPUT_DIRECTORY'
    $runnerTemp=Read-CiEnvironment 'RUNNER_TEMP'
    Assert-Ci ($runnerTemp -is [string] -and [IO.Path]::IsPathFullyQualified($runnerTemp) -and (Test-Path -LiteralPath $runnerTemp -PathType Container))
    $tempRoot=[IO.Path]::GetFullPath($runnerTemp).TrimEnd([IO.Path]::DirectorySeparatorChar)+[IO.Path]::DirectorySeparatorChar
    $run=[IO.Path]::GetFullPath((Join-Path $tempRoot 'n09-offline-suite-01'))
    Assert-Ci ($run.StartsWith($tempRoot,[StringComparison]::OrdinalIgnoreCase) -and -not (Test-Path -LiteralPath $run))
    New-Item -ItemType Directory -Path $run -ErrorAction Stop|Out-Null
    $owner=[Security.Principal.WindowsIdentity]::GetCurrent().User.Value
    $acl=[Security.AccessControl.DirectorySecurity]::new();$acl.SetAccessRuleProtection($true,$false)
    $acl.SetOwner([Security.Principal.SecurityIdentifier]::new($owner))
    foreach($sid in @($owner,'S-1-5-18')){$acl.AddAccessRule([Security.AccessControl.FileSystemAccessRule]::new([Security.Principal.SecurityIdentifier]::new($sid),[Security.AccessControl.FileSystemRights]::FullControl,[Security.AccessControl.InheritanceFlags]'ContainerInherit,ObjectInherit',[Security.AccessControl.PropagationFlags]::None,[Security.AccessControl.AccessControlType]::Allow))}
    Set-Acl -LiteralPath $run -AclObject $acl
    Assert-PrivateCiDirectory $run $owner $true
    foreach($name in @('evidence','build','temp')){
        $childDirectory=Join-Path $run $name
        New-Item -ItemType Directory -Path $childDirectory -ErrorAction Stop|Out-Null
        $childAcl=Get-Acl -LiteralPath $childDirectory
        $childAcl.SetOwner([Security.Principal.SecurityIdentifier]::new($owner))
        Set-Acl -LiteralPath $childDirectory -AclObject $childAcl
        Assert-PrivateCiDirectory $childDirectory $owner $false
    }
    $evidence=Join-Path $run 'evidence';$outputPrivate=$true
    $stage='INPUTS'
    $expectedSources=[ordered]@{
        'QueueMetadataProbe.v2.cs'='D5DC2DC35899C9906A14B667CFF638B8604ACBC1040EE9B5693696700D1CD369'
        'QueueProbeOfflineTests.v3.cs'='2B79CF7BF241E0D5BAE3A2E92A90E4A18639396FD49E0E6F4F613FCF85FFE1D3'
    }
    Assert-Ci (@($profile.Sources).Count -eq 2 -and @($profile.Files).Count -eq 4)
    $sourceOrder=[string[]]@('QueueMetadataProbe.v2.cs','QueueProbeOfflineTests.v3.cs')
    for($i=0;$i -lt 2;$i++){Assert-Ci ($profile.Sources[$i].Path -ceq $sourceOrder[$i] -and $profile.Sources[$i].SHA256 -ceq $expectedSources[$sourceOrder[$i]])}
    $allowedNames=@('QueueMetadataProbe.v2.cs','QueueProbeOfflineTests.v3.cs','portableSuiteContract.psm1','Invoke-OfflineSuiteCi.ps1')
    $seen=[Collections.Generic.HashSet[string]]::new([StringComparer]::Ordinal)
    foreach($binding in $profile.Files){
        Assert-Ci ($binding.Path -is [string] -and $binding.Path -cin $allowedNames -and $seen.Add($binding.Path) -and $binding.SHA256 -is [string] -and $binding.SHA256 -cmatch '^[A-F0-9]{64}$')
        if($binding.Path -cin @($expectedSources.Keys)){Assert-Ci ($binding.SHA256 -ceq $expectedSources[$binding.Path])}
        $null=Open-CiFile (Join-Path $PSScriptRoot $binding.Path) $binding.SHA256
    }
    Assert-Ci ($seen.Count -eq 4)
    $stage='CONTRACT'
    Import-Module -Name (Join-Path $PSScriptRoot 'portableSuiteContract.psm1') -Force -ErrorAction Stop
    $cases=@(Get-OfflineSuiteCases)
    Assert-Ci ($cases.Count -eq 19)
    $stage='TOOLCHAIN'
    $framework='C:\Windows\Microsoft.NET\Framework64\v4.0.30319'
    $compiler=Join-Path $framework 'csc.exe'
    Assert-Ci (-not (Test-Path -LiteralPath (Join-Path $framework 'csc.exe.local')))
    $compilerFile=Open-CiFile $compiler
    $signature=Get-AuthenticodeSignature -LiteralPath $compiler
    Assert-Ci ($signature.Status -eq 'Valid' -and $null -ne $signature.SignerCertificate -and $signature.SignerCertificate.Subject -match '(?:^|,\s*)O=Microsoft Corporation(?:,|$)')
    $compilerVersion=Read-CiVersion $compiler
    $references=[Collections.Generic.List[object]]::new()
    foreach($name in @('mscorlib.dll','System.dll','System.Core.dll')){
        $path=Join-Path $framework $name;$file=Open-CiFile $path
        $references.Add([ordered]@{Name=$name;SHA256=$file.SHA256;Version=(Read-CiVersion $path)})
    }
    $configuration=[Collections.Generic.List[object]]::new()
    Assert-Ci (Test-Path -LiteralPath (Join-Path $framework 'clr.dll') -PathType Leaf)
    foreach($name in @('csc.exe.config','csc.rsp','clr.dll','CONFIG\machine.config')){
        $path=Join-Path $framework $name
        if(Test-Path -LiteralPath $path -PathType Leaf){$file=Open-CiFile $path;$configuration.Add([ordered]@{Name=$name;Present=$true;SHA256=$file.SHA256})}
        else{$configuration.Add([ordered]@{Name=$name;Present=$false;SHA256=''})}
    }
    $parserFiles=[Collections.Generic.List[object]]::new()
    foreach($name in @('System.Reflection.Metadata.dll','System.Collections.Immutable.dll')){
        $path=Join-Path $PSHOME $name;$file=Open-CiFile $path
        $parserFiles.Add([ordered]@{Name=$name;SHA256=$file.SHA256})
    }
    Assert-Ci ([string]::Equals([System.Reflection.PortableExecutable.PEReader].Assembly.Location,(Join-Path $PSHOME 'System.Reflection.Metadata.dll'),[StringComparison]::OrdinalIgnoreCase))
    Assert-Ci ([string]::Equals([System.Collections.Immutable.ImmutableArray].Assembly.Location,(Join-Path $PSHOME 'System.Collections.Immutable.dll'),[StringComparison]::OrdinalIgnoreCase))
    $toolchain=[ordered]@{CompilerSHA256=$compilerFile.SHA256;CompilerVersion=$compilerVersion;CompilerSignature='VALID_MICROSOFT_CORPORATION';References=$references.ToArray();ConfigurationAndRuntime=$configuration.ToArray();AutoCscRspSuppressed=$true;ParserFiles=$parserFiles.ToArray();ExactLocalCompilerOrArtifactEqualityClaimed=$false}
    $stage='COMPILER'
    $builtPath=Join-Path $run 'build\QueueProbeOfflineTests.v3.exe'
    $arguments=@('/noconfig','/nologo','/target:exe','/platform:x64','/optimize+','/debug-','/nostdlib+','/main:KiteQueueMetadata.QueueOfflineTests',('/out:'+$builtPath),('/reference:'+(Join-Path $framework 'mscorlib.dll')),('/reference:'+(Join-Path $framework 'System.dll')),('/reference:'+(Join-Path $framework 'System.Core.dll')),(Join-Path $PSScriptRoot 'QueueMetadataProbe.v2.cs'),(Join-Path $PSScriptRoot 'QueueProbeOfflineTests.v3.cs'))
    $compilerAttempts=1
    $compile=Invoke-CiOwnedChild 'COMPILER' $compiler $arguments 4096 256
    $children.Add($compile)
    Assert-Ci ($compile.Code -ceq 'NONE' -and $compile.ExitCode -eq 0 -and $compile.Stopped -and -not $compile.TimedOut -and $compile.CaptureComplete)
    $stage='BUILT_ARTIFACT'
    $outputs=@(Get-ChildItem -LiteralPath (Join-Path $run 'build') -Force)
    Assert-Ci ($outputs.Count -eq 1 -and -not $outputs[0].PSIsContainer -and $outputs[0].Name -ceq 'QueueProbeOfflineTests.v3.exe')
    $image=Open-CiFile $builtPath;$builtHash=$image.SHA256
    $stage='METADATA_ENTRY'
    Assert-CiBuiltEntryPoint $image
    $entryVerified=$true
    $stage='SUITE'
    $suiteAttempts=1
    $suite=Invoke-CiOwnedChild 'OFFLINE_SUITE' $builtPath @() 4096 256
    $children.Add($suite)
    $stage='TRANSCRIPT'
    $observedExit=if($null -eq $suite.ExitCode){[int]-1}else{[int]$suite.ExitCode}
    $verdict=Test-OfflineSuiteTranscript -Stdout $suite.PrivateStdout -ExitCode $observedExit -StderrCharacters ([int]$suite.StderrCharacters) -ChildStopped ([bool]$suite.Stopped) -TimedOut ([bool]$suite.TimedOut) -CaptureComplete ([bool]$suite.CaptureComplete)
    Assert-Ci ($verdict -is [Collections.IDictionary] -and $verdict.Count -eq 6)
    $keys=@('Format','Outcome','PassedCaseCount','Total','Code','QueueSafetyEvidence')
    foreach($key in $verdict.Keys){Assert-Ci ($key -cin $keys)}
    Assert-Ci ($verdict.Format -is [string] -and $verdict.Format -ceq 'N09.SuiteTranscript.Result.v1' -and $verdict.Outcome -is [string] -and $verdict.Outcome -cin @('PASS','FAIL') -and $verdict.PassedCaseCount -is [int] -and $verdict.PassedCaseCount -ge 0 -and $verdict.PassedCaseCount -le 19 -and $verdict.Total -is [int] -and $verdict.Total -eq 19)
    Assert-Ci ($verdict.Code -is [string] -and $verdict.Code -cin @('NONE','INPUT_SCHEMA','TIMEOUT','CHILD_NOT_STOPPED','CAPTURE','PROCESS_EXIT','STDERR','OUTPUT_LIMIT','TRANSCRIPT','CASE_ORDER','SUMMARY'))
    Assert-Ci ($verdict.QueueSafetyEvidence -is [string] -and $verdict.QueueSafetyEvidence -ceq $queueEvidence)
    $parserCode=$verdict.Code;$passed=$verdict.PassedCaseCount
    Assert-Ci ($suite.Code -ceq 'NONE' -and $verdict.Outcome -ceq 'PASS' -and $verdict.Code -ceq 'NONE' -and $passed -eq 19 -and $verdict.Total -eq 19)
    $outcome='PASS';$code='NONE';$stage='COMPLETE'
}catch{$outcome='FAIL';$code='SUITE_CI_STAGE_FAILED'}
finally{
    for($i=$held.Count-1;$i -ge 0;$i--){try{$held[$i].Dispose()}catch{$outcome='FAIL';$code='INPUT_DISPOSE_FAILED';$stage='DISPOSE'}}
}
$safeChildren=@($children|ForEach-Object{[ordered]@{Kind=$_.Kind;Stage=$_.Stage;Started=$_.Started;Identity=$_.Identity;ExitCode=$_.ExitCode;Stopped=$_.Stopped;TimedOut=$_.TimedOut;CaptureComplete=$_.CaptureComplete;Code=$_.Code;StdoutCharacters=$_.StdoutCharacters;StderrCharacters=$_.StderrCharacters}})
$result=[ordered]@{Format='N09.SuiteCi.Result.v1';Outcome=$outcome;Code=$code;Stage=$stage;ApprovalIdentifier=$Approval;ProfileSHA256=$ManifestSha256;CI=$ci;Toolchain=$toolchain;NewBuiltImageSHA256=$builtHash;OfflineEntryPointVerified=$entryVerified;ExpectedEntryPoint='KiteQueueMetadata.QueueOfflineTests.Main';CompilerAttempts=$compilerAttempts;SuiteAttempts=$suiteAttempts;AutomaticSuiteOrCompileRetries=0;Children=$safeChildren;PassedCaseCount=$passed;ExpectedCaseCount=19;ParserCode=$parserCode;QueueSafetyEvidence=$queueEvidence;QueueCallInstrumentationClaimed=$false;DirectCreatedChildSupervisionOnly=$true;LocalSACAdmissionClaimed=$false;BrokerRequests=0;PostgreSQLActions=0;CredentialPrompts=0;EvidenceWritten=$false}
if($outputPrivate -and $null -ne $evidence){
    try{
        $result.EvidenceWritten=$true
        $bytes=[Text.UTF8Encoding]::new($false).GetBytes(($result|ConvertTo-Json -Depth 14))
        $file=[IO.File]::Open((Join-Path $evidence 'result-01.json'),[IO.FileMode]::CreateNew,[IO.FileAccess]::Write,[IO.FileShare]::None)
        try{$file.Write($bytes,0,$bytes.Length)}finally{$file.Dispose()}
    }catch{$result.EvidenceWritten=$false;$result.Outcome='FAIL';$result.Code='RESULT_WRITE_FAILED';$result.Stage='EVIDENCE'}
}
$result|ConvertTo-Json -Depth 14 -Compress
if($result.Outcome -ne 'PASS'){exit 1}
exit 0
