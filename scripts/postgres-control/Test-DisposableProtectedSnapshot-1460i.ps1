# Inert tests. No pinned private path, PostgreSQL process, or SQL is accessed.
$ErrorActionPreference='Stop'
$tokens=$null;$errors=$null
$ast=[Management.Automation.Language.Parser]::ParseFile((Join-Path $PSScriptRoot 'Save-DisposableProtectedSnapshot-1460i.ps1'),[ref]$tokens,[ref]$errors)
$items=@($ast.FindAll({param($n) $n -is [Management.Automation.Language.FunctionDefinitionAst] -and $n.Name -ceq 'SaveProtectedSnapshot'},$true))
if (@($errors).Count -or $items.Count -ne 1) { throw 'SOURCE_SHAPE_REJECTED' }
. ([scriptblock]::Create($items[0].Extent.Text))
$base=Join-Path ([IO.Path]::GetTempPath()) ('snapshot-inert-' + [Guid]::NewGuid().ToString('N'))
[IO.Directory]::CreateDirectory($base) | Out-Null
$write={param($path,$text) $s=[IO.File]::Open($path,[IO.FileMode]::CreateNew,[IO.FileAccess]::Write,[IO.FileShare]::None);try{$bytes=[Text.UTF8Encoding]::new($false).GetBytes($text);$s.Write($bytes,0,$bytes.Length);$s.Flush($true)}finally{$s.Dispose()}}
$good={param($path) if (-not (Test-Path -LiteralPath $path)) { throw 'FIXTURE_PATH_MISSING' }}
try {
    foreach($scenario in @('same','changed','capture-failure','acl-failure','write-failure')) { [IO.Directory]::CreateDirectory((Join-Path $base $scenario)) | Out-Null }
    $d=Join-Path $base 'same'
    if((SaveProtectedSnapshot Before $d {'same'} $write $good) -cne 'PROTECTED_BEFORE_PERSISTED'){throw 'BEFORE_FAILED'}
    if((SaveProtectedSnapshot After $d {'same'} $write $good) -cne 'PROTECTED_SNAPSHOT_UNCHANGED'){throw 'EQUALITY_FAILED'}
    if((Get-Content -LiteralPath (Join-Path $d 'protected-comparison.json') -Raw | ConvertFrom-Json).status -cne 'UNCHANGED'){throw 'EQUALITY_RESULT_FAILED'}
    $d=Join-Path $base 'changed'; SaveProtectedSnapshot Before $d {'one'} $write $good | Out-Null
    $failed=$false;try{SaveProtectedSnapshot After $d {'two'} $write $good | Out-Null}catch{$failed=$_.Exception.Message -ceq 'PROTECTED_SNAPSHOT_CHANGED'}
    if(-not $failed -or (Get-Content -LiteralPath (Join-Path $d 'protected-comparison.json') -Raw | ConvertFrom-Json).status -cne 'CHANGED'){throw 'CHANGE_NOT_DETECTED'}
    $d=Join-Path $base 'capture-failure'; SaveProtectedSnapshot Before $d {'one'} $write $good | Out-Null
    $failed=$false;try{SaveProtectedSnapshot After $d {throw 'CAPTURE_FAILED'} $write $good | Out-Null}catch{$failed=$_.Exception.Message -ceq 'CAPTURE_FAILED'}
    if(-not $failed -or (Get-Content -LiteralPath (Join-Path $d 'protected-comparison.json') -Raw | ConvertFrom-Json).status -cne 'UNAVAILABLE'){throw 'CAPTURE_FAILURE_HIDDEN'}
    $d=Join-Path $base 'acl-failure';$failed=$false
    try{SaveProtectedSnapshot Before $d {'one'} $write {param($path) throw 'ACL_REJECTED'} | Out-Null}catch{$failed=$_.Exception.Message -ceq 'ACL_REJECTED'}
    if(-not $failed -or @(Get-ChildItem -LiteralPath $d -Force).Count){throw 'ACL_FAILURE_HIDDEN'}
    $d=Join-Path $base 'write-failure';SaveProtectedSnapshot Before $d {'one'} $write $good | Out-Null
    $failed=$false;try{SaveProtectedSnapshot After $d {'one'} {param($path,$text) throw 'DISK_FAILED'} $good | Out-Null}catch{$failed=$_.Exception.Message -ceq 'DISK_FAILED'}
    if(-not $failed -or (Test-Path -LiteralPath (Join-Path $d 'protected-comparison.json'))){throw 'WRITE_FAILURE_HIDDEN'}
    'PASS: unchanged, changed, unavailable capture, denied ACL and failed evidence write'
} finally {
    foreach($scenario in @('same','changed','capture-failure','acl-failure','write-failure')){
        $dir=Join-Path $base $scenario
        foreach($name in @('protected-before.json','protected-after.json','protected-comparison.json')){$file=Join-Path $dir $name;if([IO.File]::Exists($file)){[IO.File]::Delete($file)}}
        if([IO.Directory]::Exists($dir)){[IO.Directory]::Delete($dir)}
    }
    if([IO.Directory]::Exists($base)){[IO.Directory]::Delete($base)}
}
