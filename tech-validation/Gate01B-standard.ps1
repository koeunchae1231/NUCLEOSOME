[CmdletBinding()]
param([Parameter(Mandatory)][ValidatePattern('^[a-fA-F0-9]{32}$')][string]$RunId)

$ErrorActionPreference = 'Stop'
$id = ([guid]::ParseExact($RunId,'N')).ToString('N')
$directory = 'D:\Projects\NUCLEOSOME\target\verification\gate-01b'
$probe = Join-Path $directory 'Gate01BProbe.exe'
$path = Join-Path $directory "standard-$id.txt"
$identity = [Security.Principal.WindowsIdentity]::GetCurrent()
try {
    if ([Security.Principal.WindowsPrincipal]::new($identity).IsInRole(
        [Security.Principal.WindowsBuiltInRole]::Administrator)) { throw 'Use the non-elevated test console' }
    $lines = @(& $probe --standard $id)
    $status = $LASTEXITCODE
    $lines | Write-Output
    if ($status -ne 0) { throw "Standard probe exited with code $status" }
    $evidence = @($lines | Where-Object { $_ -clike "G01B1|$id|$($identity.User.Value)|*" })
    if ($evidence.Count -ne 1 -or $evidence[0] -cnotmatch '^[\x20-\x7e]{1,4096}$') {
        throw 'Expected exactly one printable G01B1 evidence line'
    }
    $bytes = [Text.Encoding]::ASCII.GetBytes($evidence[0])
    $file = [IO.FileStream]::new($path,[IO.FileMode]::CreateNew,[IO.FileAccess]::Write,[IO.FileShare]::None)
    try { $file.Write($bytes,0,$bytes.Length); $file.Flush($true) }
    finally { $file.Dispose() }
    Write-Host "Evidence saved: $path"
}
finally { $identity.Dispose() }
