#Requires -Version 7.2
[CmdletBinding()]
param(
    [Parameter(Mandatory)][string] $Python,
    [Parameter(Mandatory)][string] $JavaHome,
    [Parameter(Mandatory)][string] $MavenCommand
)

Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'
$PSNativeCommandUseErrorActionPreference = $false

if (!$IsWindows) { throw 'The simulated PAPER session runner requires Windows.' }
$repo = (Resolve-Path -LiteralPath (Join-Path $PSScriptRoot '..')).Path
$pythonPath = (Get-Item -LiteralPath $Python).FullName
$jdk = (Get-Item -LiteralPath $JavaHome).FullName
$maven = (Get-Item -LiteralPath $MavenCommand).FullName
if ([IO.Path]::GetFileName($pythonPath) -ine 'python.exe' -or
    [IO.Path]::GetFileName($maven) -ine 'mvn.cmd' -or
    !(Test-Path -LiteralPath (Join-Path $jdk 'bin/javac.exe') -PathType Leaf)) {
    throw 'Select the existing Python environment, full JDK and local Maven installation.'
}

# Direct local Maven in offline mode prevents a Maven Wrapper download.
$target = Join-Path $repo 'target'
[void][IO.Directory]::CreateDirectory($target)
$scratch = Join-Path $target ('paper-session-' + [Guid]::NewGuid().ToString('N'))
if (Test-Path -LiteralPath $scratch) { throw 'The synthetic session directory already exists.' }
[void][IO.Directory]::CreateDirectory($scratch)
$fixture = Join-Path $scratch 'signals.json'
$overrides = [ordered]@{
    JAVA_HOME = $jdk
    MAVEN_ARGS = $null
    MAVEN_SKIP_RC = '1'
    PYTHONPATH = Join-Path $repo 'apps/strategy-engine/src'
    PYTHONOPTIMIZE = $null
    TRADING_MODE = 'PAPER'
    ENABLE_LIVE_TRADING = 'false'
    EMERGENCY_STOP = 'true'
}
$saved = @{}
Push-Location -LiteralPath $repo
try {
    foreach ($key in $overrides.Keys) {
        $saved[$key] = [Environment]::GetEnvironmentVariable($key, 'Process')
        [Environment]::SetEnvironmentVariable($key, $overrides[$key], 'Process')
    }
    & $pythonPath -B -s -X "pycache_prefix=$scratch" 'apps/strategy-engine/tests/test_causal_qualification_handoff.py' --output $fixture
    if ($LASTEXITCODE -ne 0 -or !(Test-Path -LiteralPath $fixture -PathType Leaf)) {
        throw 'The offline Python strategy export failed.'
    }

    $mavenArgs = @('-o', '-B', '-ntp', '-pl', 'apps/trading-core', '-Dtest=PythonPaperSessionIntegrationTest',
        "-Dpaper.python.signal.fixture=$fixture", '-DskipUnitTests=false', '-DskipTests=false', '-Dmaven.test.skip=false', 'test')
    $lines = @(& $maven @mavenArgs)
    $result = $LASTEXITCODE
    $lines | Write-Output
    if ($result -ne 0 -or @($lines | Where-Object { $_ -ceq 'OFFLINE_PYTHON_PAPER_SESSION_PASSED' }).Count -ne 1) {
        throw 'The Java PAPER lifecycle test failed or did not run.'
    }
} finally {
    foreach ($key in $saved.Keys) {
        [Environment]::SetEnvironmentVariable($key, $saved[$key], 'Process')
    }
    Pop-Location
    if (Test-Path -LiteralPath $fixture -PathType Leaf) { Remove-Item -LiteralPath $fixture }
    [IO.Directory]::Delete($scratch)
}
