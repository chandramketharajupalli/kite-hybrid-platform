# Dot-source in the disposable owner console with the pinned private ACL helpers.
# The calling packet persists the before snapshot first and handles final evidence.
function Invoke-DisposableInitdbLease {
    param([string]$LeasePath, [scriptblock]$OpenPrivateFile, [scriptblock]$Initialize, [ref]$CredentialResult)
    $ErrorActionPreference = 'Stop'
    if ($null -ne $CredentialResult.Value) { throw 'DISPOSABLE_CREDENTIAL_RESULT_NOT_EMPTY' }
    $random = [byte[]]::new(32)
    $characters = [char[]]::new(44)
    $bytes = [byte[]]::new(45)
    $rng = [Security.Cryptography.RandomNumberGenerator]::Create()
    $secret = [Security.SecureString]::new()
    $created = $false
    try {
        $rng.GetBytes($random)
        $count = [Convert]::ToBase64CharArray($random, 0, $random.Length, $characters, 0)
        for ($index = 0; $index -lt $count; $index++) {
            $secret.AppendChar($characters[$index])
            $bytes[$index] = [byte]$characters[$index]
        }
        $secret.MakeReadOnly()
        $bytes[$count] = 10
        try {
            $stream = & $OpenPrivateFile $LeasePath
            $created = $true
            try {
                $stream.Write($bytes, 0, $count + 1)
                $stream.Flush($true)
            } finally {
                $stream.Dispose()
            }
            & $Initialize $LeasePath
        } finally {
            if ($created) {
                [IO.File]::Delete($LeasePath)
                $remaining = @(Get-ChildItem -LiteralPath ([IO.Path]::GetDirectoryName($LeasePath)) -Force -ErrorAction Stop |
                    Where-Object Name -eq ([IO.Path]::GetFileName($LeasePath)))
                if ($remaining.Count) { throw 'DISPOSABLE_CREDENTIAL_CLEANUP_FAILED' }
            }
        }
        $CredentialResult.Value = $secret
        $secret = $null
    } finally {
        if ($null -ne $secret) { $secret.Dispose() }
        $rng.Dispose()
        [Array]::Clear($random, 0, $random.Length)
        [Array]::Clear($characters, 0, $characters.Length)
        [Array]::Clear($bytes, 0, $bytes.Length)
    }
}

function Wait-DisposableInitdbProcess {
    param($Process, [int]$TimeoutMs)
    try {
        if (!$Process.WaitForExit($TimeoutMs)) {
            if (!$Process.HasExited) { $Process.Kill() }
            if (!$Process.WaitForExit(5000)) { throw 'DISPOSABLE_INITDB_TERMINATION_UNCONFIRMED' }
            throw 'DISPOSABLE_INITDB_TIMEOUT'
        }
        if ($Process.ExitCode -ne 0) { throw 'DISPOSABLE_INITDB_FAILED' }
    } finally {
        $Process.Dispose()
    }
}

function Initialize-DisposableCredential {
    param([Parameter(Mandatory)][string]$Approval,
          [Parameter(Mandatory)][ref]$CredentialResult,
          [Parameter(Mandatory)][datetime]$DeadlineUtc)
    $ErrorActionPreference = 'Stop'
    if ($Approval -cne 'PHASE-14.60H-NATIVE-PAPER-DB-01') { throw 'EXACT_APPROVAL_REQUIRED' }
    $owner = [Security.Principal.SecurityIdentifier]::new('S-1-5-21-3594510421-3482233528-791799643-1001')
    $system = [Security.Principal.SecurityIdentifier]::new('S-1-5-18')
    $identity = [Security.Principal.WindowsIdentity]::GetCurrent()
    if ($identity.User.Value -cne $owner.Value -or
        ([Security.Principal.WindowsPrincipal]$identity).IsInRole([Security.Principal.WindowsBuiltInRole]::Administrator)) {
        throw 'DISPOSABLE_OWNER_REJECTED'
    }
    $root = 'C:\Users\Chandram K\AppData\Local\KitePaperIntegration-14.60h-01'
    $data = Join-Path $root 'data'
    $evidence = Join-Path $root 'evidence'
    $before = Join-Path $evidence 'protected-before.json'
    $lease = Join-Path $evidence 'initdb.pw'
    $executable = 'C:\Program Files\PostgreSQL\18\bin\initdb.exe'
    foreach ($directory in @($root, $evidence)) {
        NoReparse $directory
        PrivateAcl (Get-Acl -LiteralPath $directory) $true
    }
    NoReparse $before
    PrivateAcl (Get-Acl -LiteralPath $before) $false
    if ((Get-Item -LiteralPath $before).Length -le 0 -or (Test-Path -LiteralPath $data) -or
        (Test-Path -LiteralPath $lease) -or $DeadlineUtc.Kind -ne 'Utc') { throw 'DISPOSABLE_INITDB_PREFLIGHT_FAILED' }
    if ((Get-FileHash -LiteralPath $executable -Algorithm SHA256).Hash -cne
        'D59423EA6106821670EA7289B6D5476FEB8741D5FDC8537DE25F22DDA1F13532') { throw 'DISPOSABLE_INITDB_BINARY_MISMATCH' }
    Invoke-DisposableInitdbLease $lease { param($file) NewPrivateFile $file } {
        param($file)
        $timeoutMs = [Math]::Min(120000, ($DeadlineUtc - [datetime]::UtcNow).TotalMilliseconds - 5000)
        if ($timeoutMs -lt 1) { throw 'DISPOSABLE_WINDOW_EXPIRED' }
        $start = [Diagnostics.ProcessStartInfo]::new()
        $start.FileName = $executable
        $start.WorkingDirectory = $root
        $start.UseShellExecute = $false
        $start.CreateNoWindow = $true
        # These paths are fixed by the packet. The password is never a command argument.
        $start.Arguments = '-D "' + $data + '" --username=paper_fixture_admin --pwfile="' + $file +
            '" --auth-host=scram-sha-256 --auth-local=scram-sha-256 --encoding=UTF8 --locale=C --data-checksums'
        $process = [Diagnostics.Process]::Start($start)
        Wait-DisposableInitdbProcess $process ([int][Math]::Floor($timeoutMs))
    } $CredentialResult
}
