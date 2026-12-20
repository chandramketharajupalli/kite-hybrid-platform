# Deterministic daily preflight fixtures. Every status read is an in-process fake.
$ErrorActionPreference = 'Stop'
. (Join-Path $PSScriptRoot 'Test-DailyTradingPreflight.ps1')

$healthPath = '/actuator/health/readiness'
$safetyPath = '/actuator/tradingstatus'
$brokerPath = '/api/broker/kite/auth/status'
$orderedPaths = @($healthPath, $safetyPath, $brokerPath)
$fixture = @{
    $healthPath = '{"status":"UP"}'
    $safetyPath = '{"ready":false,"mode":"PAPER","emergencyStop":true,"runtimeHalt":"HALTED"}'
    $brokerPath = '{"authenticated":true,"tokenAvailable":true,"initializationReady":true,"broker":"KITE","code":"KITE_AUTHENTICATED","loginUrl":"never-echo-fixture"}'
}

function Assert-DailyCase {
    param(
        [hashtable]$Payloads,
        [string[]]$ExpectedPaths,
        [string]$Stage,
        [string]$Reason,
        [string]$Outcome = 'HOLD'
    )

    $calls = [Collections.Generic.List[string]]::new()
    $result = Invoke-DailyTradingPreflight -Port 8099 -ReadStatus {
        param([string]$Url)
        $calls.Add($Url)
        $path = ([uri]$Url).AbsolutePath
        if (-not $Payloads.ContainsKey($path)) { throw 'never-echo-fixture' }
        return $Payloads[$path]
    }
    $expected = @($ExpectedPaths | ForEach-Object { "http://127.0.0.1:8099$_" })
    if (($calls -join '|') -cne ($expected -join '|')) { throw 'Unexpected local probe sequence.' }
    if ($result.schemaVersion -cne 'DailyTradingPreflight.v1' -or $result.stage -cne $Stage -or
            $result.result -cne $Outcome -or $result.reason -cne $Reason -or
            $result.liveTradingAuthorized -isnot [bool] -or $result.liveTradingAuthorized) {
        throw "Unexpected offline fixture decision at stage $Stage."
    }
    if (($result | ConvertTo-Json -Compress) -match 'never-echo-fixture') {
        throw 'Status payload was printed.'
    }
}

Assert-DailyCase $fixture $orderedPaths 'COMPLETE' 'PAPER_REVIEW_CAN_PROCEED' 'PAPER_PREFLIGHT_OK'

$cases = @(
    @{ Path = $healthPath; Json = '{"status":"DOWN"}'; At = 'APPLICATION'; Reason = 'APPLICATION_NOT_READY' }
    @{ Path = $healthPath; Json = '{"status":"DOWN","status":"UP"}'; At = 'APPLICATION'; Reason = 'OBSERVATION_UNAVAILABLE' }
    @{ Path = $safetyPath; Json = '{"ready":false,"mode":"LIVE","emergencyStop":true,"runtimeHalt":"HALTED"}'; At = 'PAPER_SAFETY'; Reason = 'SAFE_PAPER_HOLD_REQUIRED' }
    @{ Path = $safetyPath; Json = '{"ready":false,"mode":"PAPER","emergencyStop":"true","runtimeHalt":"HALTED"}'; At = 'PAPER_SAFETY'; Reason = 'SAFE_PAPER_HOLD_REQUIRED' }
    @{ Path = $safetyPath; Json = '{"ready":true,"mode":"PAPER","emergencyStop":true,"runtimeHalt":"HALTED"}'; At = 'PAPER_SAFETY'; Reason = 'SAFE_PAPER_HOLD_REQUIRED' }
    @{ Path = $safetyPath; Json = $null; At = 'PAPER_SAFETY'; Reason = 'OBSERVATION_UNAVAILABLE' }
    @{ Path = $brokerPath; Json = '{"authenticated":false,"initializationReady":false,"broker":"KITE","code":"KITE_AUTH_REQUIRED","loginUrl":"never-echo-fixture"}'; At = 'KITE_SESSION'; Reason = 'OWNER_INTERACTIVE_LOGIN_REQUIRED' }
    @{ Path = $brokerPath; Json = '{"authenticated":true,"tokenAvailable":true,"initializationReady":false,"broker":"KITE","code":"KITE_INITIALIZATION_PENDING"}'; At = 'KITE_SESSION'; Reason = 'KITE_INITIALIZATION_PENDING' }
    @{ Path = $brokerPath; Json = '{"authenticated":false,"tokenAvailable":true,"initializationReady":true,"broker":"KITE","code":"KITE_AUTHENTICATED"}'; At = 'KITE_SESSION'; Reason = 'KITE_SESSION_NOT_READY' }
    @{ Path = $brokerPath; Json = '{"authenticated":true,"tokenAvailable":true,"initializationReady":true,"broker":"UPSTOX","code":"KITE_AUTHENTICATED"}'; At = 'KITE_SESSION'; Reason = 'KITE_SESSION_NOT_READY' }
    @{ Path = $brokerPath; Json = 'a' * 16385; At = 'KITE_SESSION'; Reason = 'OBSERVATION_UNAVAILABLE' }
)
foreach ($case in $cases) {
    $payloads = $fixture.Clone()
    if ($null -eq $case.Json) { $payloads.Remove($case.Path) } else { $payloads[$case.Path] = $case.Json }
    $last = [Array]::IndexOf($orderedPaths, $case.Path)
    Assert-DailyCase $payloads $orderedPaths[0..$last] $case.At $case.Reason
}
Write-Output "DAILY_TRADING_PREFLIGHT_MOCK_TESTS_PASS cases=$($cases.Count + 1)"
