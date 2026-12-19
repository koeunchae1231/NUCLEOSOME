# Final verification sequence, started by scripts\final-run.cmd (build+JUnit, real JavaFX smoke, jpackage, EXE test, release ZIP).
# Each step's full output goes to docs\evidence\final-<step>.log; summary to docs\evidence\final-summary.log.
$ErrorActionPreference='Continue'
$root=(Resolve-Path "$PSScriptRoot\..").Path
Set-Location $root
$summary=New-Object System.Collections.Generic.List[string]
$utf8=New-Object Text.UTF8Encoding $false
function Save(){[IO.File]::WriteAllLines("$root\docs\evidence\final-summary.log",[string[]]$summary,$utf8)}
function Step([string]$name,[string]$file,[string]$mode){
    $sw=[Diagnostics.Stopwatch]::StartNew()
    $args2=@('-NoProfile','-ExecutionPolicy','Bypass','-File',$file)
    if($mode){$args2+=$mode}
    $out=& powershell.exe @args2 2>&1 | ForEach-Object {"$_"}
    $code=$LASTEXITCODE; $sw.Stop()
    [IO.File]::WriteAllLines("$root\docs\evidence\final-$name.log",[string[]]$out,$utf8)
    $line="{0,-10} exit={1}  {2:N1}s" -f $name,$code,$sw.Elapsed.TotalSeconds
    $summary.Add($line); Save
    if($code -ne 0){$summary.Add("STOPPED at $name"); Save; exit 1}
}
$summary.Add("start $(Get-Date -Format o)")
$os=Get-CimInstance Win32_OperatingSystem
$summary.Add("os $($os.Caption) $($os.Version) build $($os.BuildNumber) $($env:PROCESSOR_ARCHITECTURE)")
$summary.Add("jdk "+((& 'C:\Program Files\Java\jdk-24\bin\java.exe' -version 2>&1 | Select-Object -First 1) -join ''))
Save
Get-Process -Name NUCLEOSOME -ErrorAction SilentlyContinue | ForEach-Object {$summary.Add("warning: NUCLEOSOME already running pid $($_.Id)")}
Step 'build' "$root\desktop.ps1" 'build'
$reports=Get-ChildItem "$root\target\desktop\surefire-reports\*.txt" | ForEach-Object {Get-Content -LiteralPath $_.FullName -Encoding UTF8}
[IO.File]::WriteAllLines("$root\docs\evidence\final-junit.txt",[string[]]$reports,$utf8)
Step 'smoke' "$root\desktop.ps1" 'smoke'
Step 'package' "$root\desktop.ps1" 'package'
Step 'exe' "$root\verify-windows.ps1" ''
$old="$root\NUCLEOSOME-Windows-x64-1.0.0.zip"
$keep="$root\target\previous-NUCLEOSOME-Windows-x64-1.0.0.zip"
if((Test-Path -LiteralPath $old) -and !(Test-Path -LiteralPath $keep)){Move-Item -LiteralPath $old -Destination $keep}
Step 'release' "$root\desktop.ps1" 'release'
$summary.Add("ALL PASS $(Get-Date -Format o)"); Save
