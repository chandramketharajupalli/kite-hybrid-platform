Set-StrictMode -Version 3

function Get-OfflineSuiteCases {
    @(
        'layout_and_offsets',
        'mixed_event_aggregates',
        'windows_bool_nonzero',
        'empty_first_count',
        'empty_at_peek_race',
        'concurrent_count_observations',
        'fixed_cap_and_prefix_only',
        'invalid_standard_handles',
        'non_console_standard_handles',
        'api_false_and_error_capture',
        'invalid_returned_count',
        'api_exception_cleanup',
        'invalid_clock_and_deadline',
        'poisoned_payload_invariance',
        'json_output_allowlist',
        'unknown_types_opaque',
        'evidence_directory_acl',
        'evidence_file_acl',
        'native_import_allowlist'
    )
}

function Test-OfflineSuiteTranscript {
    [CmdletBinding()]
    param(
        # Validate semantic scalar types before using values. Untyped object
        # parameters deliberately prevent automatic string/bool coercion.
        [Parameter(Mandatory=$true)][AllowNull()][AllowEmptyString()][object]$Stdout,
        [Parameter(Mandatory=$true)][AllowNull()][object]$ExitCode,
        [Parameter(Mandatory=$true)][AllowNull()][object]$StderrCharacters,
        [Parameter(Mandatory=$true)][AllowNull()][object]$ChildStopped,
        [Parameter(Mandatory=$true)][AllowNull()][object]$TimedOut,
        [Parameter(Mandatory=$true)][AllowNull()][object]$CaptureComplete
    )
    $result=[ordered]@{
        Format='N09.SuiteTranscript.Result.v1'
        Outcome='FAIL'
        PassedCaseCount=[int]0
        Total=[int]19
        Code='INPUT_SCHEMA'
        QueueSafetyEvidence='SOURCE_REVIEW_AND_PINNED_ENTRYPOINT_NOT_INSTRUMENTATION'
    }
    if ($Stdout -isnot [string] -or $ExitCode -isnot [int] -or
        $StderrCharacters -isnot [int] -or $StderrCharacters -lt 0 -or
        $ChildStopped -isnot [bool] -or $TimedOut -isnot [bool] -or
        $CaptureComplete -isnot [bool]) { return $result }
    if ($TimedOut) { $result.Code='TIMEOUT';return $result }
    if (-not $ChildStopped) { $result.Code='CHILD_NOT_STOPPED';return $result }
    if (-not $CaptureComplete) { $result.Code='CAPTURE';return $result }
    if ($ExitCode -ne 0) { $result.Code='PROCESS_EXIT';return $result }
    if ($StderrCharacters -ne 0) { $result.Code='STDERR';return $result }
    if ($Stdout.Length -gt 4096) { $result.Code='OUTPUT_LIMIT';return $result }
    $result.Code='TRANSCRIPT'
    foreach ($character in $Stdout.ToCharArray()) {
        $number=[int]$character
        if ($number -gt 126 -or ($number -lt 32 -and $number -ne 10 -and $number -ne 13)) { return $result }
    }
    $lf=[string][char]10
    $crlf=[string][char]13+[char]10
    # The only normalization is CRLF -> LF. No trimming, empty-line removal,
    # Unicode folding or whitespace rewriting is allowed.
    $normalized=$Stdout.Replace($crlf,$lf)
    if ($normalized.IndexOf([char]13) -ge 0 -or -not $normalized.EndsWith($lf,[StringComparison]::Ordinal)) { return $result }
    $body=$normalized.Substring(0,$normalized.Length-1)
    $lines=$body.Split([char]10)
    if ($lines.Length -ne 20) { return $result }
    $cases=@(Get-OfflineSuiteCases)
    for ($index=0;$index -lt 19;$index++) {
        if ($lines[$index] -cne ('QUEUE_OFFLINE_TEST_PASS '+$cases[$index])) {
            $result.Code='CASE_ORDER'
            return $result
        }
        $result.PassedCaseCount++
    }
    if ($lines[19] -cne 'QUEUE_OFFLINE_SUMMARY Passed=19; Total=19; NativeQueueCalls=0') {
        $result.Code='SUMMARY'
        return $result
    }
    $result.Outcome='PASS'
    $result.Code='NONE'
    return $result
}

Export-ModuleMember -Function Get-OfflineSuiteCases,Test-OfflineSuiteTranscript
