# Observe an already running local application. This entry point only reads status.
[CmdletBinding()]
param(
    [switch]$ObserveLocal,
    [ValidateRange(1024, 65535)][int]$Port = 8080
)

function ConvertFrom-DailyStatus([string]$Raw) {
    if ([string]::IsNullOrWhiteSpace($Raw) -or $Raw.Length -gt 16384) {
        throw 'Invalid status response.'
    }
    $document = [System.Text.Json.JsonDocument]::Parse($Raw)
    try {
        if ($document.RootElement.ValueKind -ne [System.Text.Json.JsonValueKind]::Object) {
            throw 'Invalid status response.'
        }
        $members = [Collections.Generic.Dictionary[string, string]]::new([StringComparer]::Ordinal)
        foreach ($member in $document.RootElement.EnumerateObject()) {
            if (-not $members.TryAdd($member.Name, $member.Value.GetRawText())) {
                throw 'Invalid status response.'
            }
        }
        return ,$members
    } finally {
        $document.Dispose()
    }
}

function Invoke-DailyTradingPreflight {
    param(
        [Parameter(Mandatory)][scriptblock]$ReadStatus,
        [ValidateRange(1024, 65535)][int]$Port = 8080
    )

    $ErrorActionPreference = 'Stop'
    $origin = "http://127.0.0.1:$Port"
    $report = [ordered]@{
        schemaVersion = 'DailyTradingPreflight.v1'
        result = 'HOLD'
        stage = 'APPLICATION'
        reason = 'APPLICATION_NOT_READY'
        liveTradingAuthorized = $false
    }
    try {
        $health = ConvertFrom-DailyStatus (& $ReadStatus "$origin/actuator/health/readiness")
        if ($health['status'] -cne '"UP"') { return [pscustomobject]$report }

        $report.stage = 'PAPER_SAFETY'
        $report.reason = 'SAFE_PAPER_HOLD_REQUIRED'
        $safety = ConvertFrom-DailyStatus (& $ReadStatus "$origin/actuator/tradingstatus")
        if ($safety['mode'] -cne '"PAPER"' -or $safety['ready'] -cne 'false' -or
                $safety['emergencyStop'] -cne 'true' -or $safety['runtimeHalt'] -cne '"HALTED"') {
            return [pscustomobject]$report
        }

        $report.stage = 'KITE_SESSION'
        $report.reason = 'KITE_SESSION_NOT_READY'
        $broker = ConvertFrom-DailyStatus (& $ReadStatus "$origin/api/broker/kite/auth/status")
        if ($broker['broker'] -cne '"KITE"') { return [pscustomobject]$report }
        if ($broker['code'] -ceq '"KITE_AUTH_REQUIRED"' -and $broker['authenticated'] -ceq 'false' -and
                $broker['initializationReady'] -ceq 'false') {
            $report.reason = 'OWNER_INTERACTIVE_LOGIN_REQUIRED'
        } elseif ($broker['code'] -ceq '"KITE_INITIALIZATION_PENDING"' -and
                $broker['authenticated'] -ceq 'true' -and $broker['tokenAvailable'] -ceq 'true' -and
                $broker['initializationReady'] -ceq 'false') {
            $report.reason = 'KITE_INITIALIZATION_PENDING'
        } elseif ($broker['code'] -ceq '"KITE_AUTHENTICATED"' -and
                $broker['authenticated'] -ceq 'true' -and $broker['tokenAvailable'] -ceq 'true' -and
                $broker['initializationReady'] -ceq 'true') {
            $report.result = 'PAPER_PREFLIGHT_OK'
            $report.stage = 'COMPLETE'
            $report.reason = 'PAPER_REVIEW_CAN_PROCEED'
        }
    } catch {
        # Errors and response bodies can contain session or server metadata.
        $report.reason = 'OBSERVATION_UNAVAILABLE'
    }
    return [pscustomobject]$report
}

if ($MyInvocation.InvocationName -ne '.') {
    if (-not $ObserveLocal) { throw 'Select -ObserveLocal for one passive loopback status check.' }
    $handler = [Net.Http.HttpClientHandler]::new()
    $handler.UseProxy = $false
    $handler.AllowAutoRedirect = $false
    $handler.UseCookies = $false
    $handler.UseDefaultCredentials = $false
    $client = [Net.Http.HttpClient]::new($handler)
    $client.Timeout = [TimeSpan]::FromSeconds(3)
    $client.MaxResponseContentBufferSize = 16384
    try {
        $outcome = Invoke-DailyTradingPreflight -Port $Port -ReadStatus {
            param([string]$Url)
            $response = $client.GetAsync($Url).GetAwaiter().GetResult()
            try {
                if ([int]$response.StatusCode -ne 200) { throw 'Status unavailable.' }
                $response.Content.ReadAsStringAsync().GetAwaiter().GetResult()
            } finally {
                $response.Dispose()
            }
        }
        $outcome | ConvertTo-Json -Compress
        if ($outcome.result -cne 'PAPER_PREFLIGHT_OK') { exit 2 }
    } finally {
        $client.Dispose()
    }
    exit 0
}
