$ErrorActionPreference='Stop'
Set-Location $PSScriptRoot
$run=Join-Path $PSScriptRoot ("target\desktop\home-"+[guid]::NewGuid().ToString("N"))
New-Item -ItemType Directory -Path $run | Out-Null
$prior=$env:JAVA_TOOL_OPTIONS
try {
    $env:JAVA_TOOL_OPTIONS='-Duser.home="'+$run+'"'
    $exe=Join-Path $PSScriptRoot 'target\desktop\windows\NUCLEOSOME\NUCLEOSOME.exe'
    $before=@(Get-Process -Name NUCLEOSOME -ErrorAction SilentlyContinue | Select-Object -ExpandProperty Id)
    $p=Start-Process -FilePath $exe -WindowStyle Hidden -PassThru
    $deadline=[datetime]::UtcNow.AddSeconds(45)
    do {
        Start-Sleep -Milliseconds 300
        $p.Refresh()
        if($p.HasExited){throw "Launcher exited before UI: $($p.ExitCode)"}
        $windows=@(Get-Process -Name NUCLEOSOME -ErrorAction SilentlyContinue | Where-Object {
            $_.Path -eq $exe -and $_.Id -notin $before -and $_.MainWindowTitle.StartsWith('NUCLEOSOME')
        })
    } while($windows.Count -eq 0 -and [datetime]::UtcNow -lt $deadline)
    if($windows.Count -ne 1){throw 'No desktop window observed'}
    $db=Test-Path -LiteralPath (Join-Path $run '.nucleosome\portfolio\vault.sqlite')
    if(!$windows[0].CloseMainWindow() -or !$p.WaitForExit(15000)){throw 'Close failed'}
    if(!$db -or $p.ExitCode -ne 0){throw "Unexpected DB or exit: $db / $($p.ExitCode)"}
    Write-Output 'PASS native launcher, JavaFX window, isolated SQLite creation and normal exit'
}finally{$env:JAVA_TOOL_OPTIONS=$prior}
& powershell.exe -NoProfile -ExecutionPolicy Bypass -File desktop.ps1 package-smoke
if($LASTEXITCODE){throw 'Packaged runtime UI failed'}
