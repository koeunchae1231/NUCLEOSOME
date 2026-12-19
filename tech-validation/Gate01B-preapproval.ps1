$ErrorActionPreference = 'Stop'
Set-StrictMode -Version Latest
if (([Security.Principal.WindowsPrincipal]::new([Security.Principal.WindowsIdentity]::GetCurrent())).IsInRole(
    [Security.Principal.WindowsBuiltInRole]::Administrator)) { throw 'Run regression in a non-elevated shell' }
$workspace = Split-Path $PSScriptRoot
$out = Join-Path $workspace 'target\verification\gate-01b'
$runner = Join-Path $PSScriptRoot 'Gate01B-admin.ps1'
$tokens = $null
$parseErrors = $null
$ast = [System.Management.Automation.Language.Parser]::ParseFile($runner,[ref]$tokens,[ref]$parseErrors)
if ($parseErrors.Count) { throw ($parseErrors | Out-String) }

function RunnerFunction([string]$name) {
    $node = $ast.Find({
        param($item)
        $item -is [System.Management.Automation.Language.FunctionDefinitionAst] -and $item.Name -eq $name
    },$false)
    if ($null -eq $node) { throw "Function not found: $name" }
    $node.Extent.Text
}
foreach ($name in 'Record','Read-RecoveryRecords','Get-RecoveryDisposition','Assert-RecoveryClear','Assert-StandardEvidence') {
    . ([scriptblock]::Create((RunnerFunction $name)))
}
function Reject([scriptblock]$action,[string]$reason) {
    try { & $action }
    catch {
        if ($_.Exception.Message -notlike "*$reason*") { throw }
        return
    }
    throw "Unexpected acceptance: $reason"
}

function Reject-Win32([scriptblock]$action,[int]$code) {
    try { & $action }
    catch {
        $cause = $_.Exception.GetBaseException()
        if ($cause -isnot [ComponentModel.Win32Exception] -or $cause.NativeErrorCode -ne $code) { throw }
        return
    }
    throw "Expected Win32 $code"
}
$null = [System.Management.Automation.Language.Parser]::ParseFile(
    (Join-Path $PSScriptRoot 'Gate01B-standard.ps1'),[ref]$tokens,[ref]$parseErrors)
if ($parseErrors.Count) { throw ($parseErrors | Out-String) }
$csc = Join-Path $env:WINDIR 'Microsoft.NET\Framework64\v4.0.30319\csc.exe'
Push-Location $workspace
try {
    & $csc /nologo /platform:x64 /warn:4 /warnaserror+ /r:System.ServiceProcess.dll "/out:$out\Gate01BProbe.exe" 'tech-validation\Gate01BProbe.cs' 'tech-validation\Gate01BDatabase.cs'
    if ($LASTEXITCODE) { throw 'Probe build failed' }
    & $csc /nologo /platform:x64 /warn:4 /warnaserror+ /target:library "/out:$out\Gate01BPaths.dll" 'tech-validation\Gate01BPaths.cs'
    if ($LASTEXITCODE) { throw 'Path helper build failed' }
    & "$out\Gate01BProbe.exe" --self-test $out
    if ($LASTEXITCODE) { throw 'Probe regression failed' }
} finally { Pop-Location }
Add-Type -Path "$out\Gate01BPaths.dll"

$run = [Guid]::NewGuid().ToString('N')
$sid = 'S-1-5-21-1-2-3-1001'
$now = [DateTime]::UtcNow
$names = @('NucGate01BOriginal_20261123','NucGate01BPdf_20261123')
$lines = @('G01B1', $run, $sid, $now.ToString('o')) + @(
    foreach ($service in $names) {
        foreach ($mask in 2,16,32,65536,262144,524288) { "scm $service mask=$mask win32=5" }
    }
    'pipe original win32=5'
    'pipe pdf win32=5'
    foreach ($path in 'bin\Gate01BProbe.exe','original\ready','pdf\ready') {
        foreach ($mask in '80000000','40000000','10000') { "file $path mask=$mask win32=5" }
    }
)
$proof = $lines -join '|'
$open = $now.AddSeconds(-1)
$close = $now.AddSeconds(1)
Assert-StandardEvidence $proof $run $sid $open $close
Reject { Assert-StandardEvidence '' $run $sid $open $close } 'Missing or mismatched'
Reject { Assert-StandardEvidence ($proof.Replace('pipe pdf win32=5','pipe pdf win32=0')) $run $sid $open $close } 'missing or failed'
Reject { Assert-StandardEvidence ($proof.Replace('pipe pdf win32=5','pipe pdf win32=2')) $run $sid $open $close } 'missing or failed'
Reject { Assert-StandardEvidence $proof ('0'*32) $sid $open $close } 'Missing or mismatched'
Reject { Assert-StandardEvidence $proof $run 'S-1-5-21-1-2-3-1002' $open $close } 'Missing or mismatched'
Reject { Assert-StandardEvidence $proof $run $sid $now.AddSeconds(1) $now.AddSeconds(2) } 'outside'
Assert-StandardEvidence $proof $run $sid $now.AddSeconds(-179) $now.AddSeconds(1)
Reject { Assert-StandardEvidence $proof $run $sid $now.AddSeconds(-181) $now.AddSeconds(-1) } 'outside'
'Standard evidence regression: complete accepted; missing, allowed, not-found, wrong run, wrong SID and stale rejected'
'Extended evidence window: observation within 180 seconds accepted; observation after close rejected'

$userSid = [Security.Principal.WindowsIdentity]::GetCurrent().User.Value
$evidenceFixture = Join-Path $out ("evidence-" + [guid]::NewGuid().ToString('N'))
$null = [IO.Directory]::CreateDirectory($evidenceFixture)
$evidencePath = Join-Path $evidenceFixture "standard-$run.txt"
$aliasPath = Join-Path $evidenceFixture 'hardlink.txt'
$junction = Join-Path $out ("junction-" + [guid]::NewGuid().ToString('N'))
try {
    $actualShape = $proof.Replace($sid,'S-1-5-21-1000000000-2000000000-3000000000-1001')
    "Printable G01B1 sample with test SID length=$($actualShape.Length), old limit=4096"
    [IO.File]::WriteAllText($evidencePath,$proof,[Text.Encoding]::ASCII)
    if ([Gate01BPaths]::ReadEvidence($evidenceFixture,$run,$userSid) -cne $proof) { throw 'Evidence read mismatch' }
    Reject { [Gate01BPaths]::ReadEvidence($evidenceFixture,$run,$sid) } 'owner does not match'
    Reject-Win32 { [Gate01BPaths]::ReadEvidence($evidenceFixture,('0'*32),$userSid) } 2
    $writer = [IO.File]::Open($evidencePath,[IO.FileMode]::Open,[IO.FileAccess]::Write,[IO.FileShare]::None)
    try { Reject-Win32 { [Gate01BPaths]::ReadEvidence($evidenceFixture,$run,$userSid) } 32 }
    finally { $writer.Dispose() }
    $null = New-Item -ItemType HardLink -Path $aliasPath -Target $evidencePath
    Reject { [Gate01BPaths]::ReadEvidence($evidenceFixture,$run,$userSid) } 'hardlinked'
    [IO.File]::Delete($aliasPath)
    $null = New-Item -ItemType Junction -Path $junction -Target $evidenceFixture
    Reject { [Gate01BPaths]::ReadEvidence($junction,$run,$userSid) } 'Reparse point'
    [IO.Directory]::Delete($junction)
    [IO.File]::WriteAllText($evidencePath,($proof + [char]13),[Text.Encoding]::ASCII)
    Reject { [Gate01BPaths]::ReadEvidence($evidenceFixture,$run,$userSid) } 'printable ASCII'
    [IO.File]::WriteAllText($evidencePath,('X'*4097),[Text.Encoding]::ASCII)
    Reject { [Gate01BPaths]::ReadEvidence($evidenceFixture,$run,$userSid) } 'type or size'
    'Evidence file regression: valid, wrong-owner, missing, locked, hardlink, junction, control-byte and oversized cases verified'
}
finally {
    if ([IO.Directory]::Exists($junction)) { [IO.Directory]::Delete($junction) }
    [IO.File]::Delete($aliasPath)
    [IO.File]::Delete($evidencePath)
    [IO.Directory]::Delete($evidenceFixture)
}

foreach ($scenario in 'timeout','forced-exit') {
    $fixture = Join-Path $out ("fault-$scenario-" + [Guid]::NewGuid().ToString('N'))
    $null = [IO.Directory]::CreateDirectory($fixture)
    $control = Join-Path $fixture 'control'
    $null = [IO.Directory]::CreateDirectory($control)
    $journal = Join-Path $control 'journal.txt'
    $residue = Join-Path $fixture 'locked.txt'
    $child = $null
    $locked = $null
    try {
        $pin = [Gate01BPaths]::Pin($fixture,$true)
        try { $rootId = [Gate01BPaths]::Id($pin) } finally { $pin.Dispose() }
        $header = "synthetic rootId=$rootId"
        $currentName = $names[0]
        $scriptText = '$ErrorActionPreference=''Stop''' + "`n" + (RunnerFunction 'Record') + "`n" +
            ('$journal = ''{0}''' -f $journal.Replace("'","''")) + "`n" +
            "Record '$header'; Record 'created $currentName'; Record 'start intent $currentName'; [Console]::WriteLine('flushed'); Start-Sleep -Seconds 30"
        $encoded = [Convert]::ToBase64String([Text.Encoding]::Unicode.GetBytes($scriptText))
        $hostExe = (Get-Process -Id $PID).Path
        $psi = [Diagnostics.ProcessStartInfo]::new($hostExe, "-NoProfile -NonInteractive -EncodedCommand $encoded")
        $psi.UseShellExecute = $false
        $psi.RedirectStandardOutput = $true
        $child = [Diagnostics.Process]::Start($psi)
        $ready = $child.StandardOutput.ReadLineAsync()
        if (-not $ready.Wait(5000) -or $ready.Result -ne 'flushed') { throw 'Synthetic child did not flush its journal' }
        if ($scenario -eq 'timeout' -and $child.WaitForExit(100)) { throw 'Expected timeout' }
        $child.Kill()
        if (-not $child.WaitForExit(5000)) { throw 'Synthetic child did not exit' }

        $baseline = (Get-Acl -LiteralPath $journal).Sddl
        $check = { param($path) if ((Get-Acl -LiteralPath $path).Sddl -cne $baseline) { throw 'Fixture protection mismatch' } }
        Reject { Read-RecoveryRecords $journal $header { throw 'Fixture protection mismatch' } } 'protection mismatch'
        $records = @(Read-RecoveryRecords $journal $header $check)
        Reject { Read-RecoveryRecords $journal 'wrong root ID' $check } 'header mismatch'
        Reject { Get-RecoveryDisposition $records $currentName 1060 } 'Cannot attest'
        Reject { Assert-RecoveryClear { param($svc) if ($svc -eq $currentName) { 1072 } else { 1060 } } $names } 'Residual'
        if (-not [IO.Directory]::Exists($fixture)) { throw 'Safe-stop fixture was lost' }

        Record "stopped $currentName"
        $records = @(Read-RecoveryRecords $journal $header $check)
        if ((Get-RecoveryDisposition $records $currentName 1060) -ne 'Absent') { throw 'Recovery did not recognize stop proof' }
        Assert-RecoveryClear { 1060 } $names
        [IO.File]::WriteAllText($residue,'synthetic')
        $locked = [IO.File]::Open($residue,[IO.FileMode]::Open,[IO.FileAccess]::Read,[IO.FileShare]::Read)
        $pin = [Gate01BPaths]::Pin($fixture,$true)
        try {
            $refused = $false
            try { [Gate01BPaths]::Prune($fixture,$pin,0) }
            catch { $refused = $_.Exception.GetBaseException() -is [ComponentModel.Win32Exception] }
            if (-not $refused -or -not [IO.File]::Exists($residue) -or -not [IO.File]::Exists($journal)) {
                throw 'Locked residue or recovery journal was not preserved'
            }
        } finally { $pin.Dispose(); $locked.Dispose(); $locked = $null }

        $pin = [Gate01BPaths]::Pin($fixture,$true)
        try {
            if ([Gate01BPaths]::Id($pin) -cne $rootId) { throw 'Fixture ID mismatch on reentry' }
            [Gate01BPaths]::Prune($fixture,$pin,0)
        } finally { $pin.Dispose() }
        if ([IO.Directory]::Exists($fixture)) { throw 'Residual fixture' }
        "Fault regression $scenario passed: flushed journal reread, ambiguity and residue rejected, locked file preserved, attested cleanup completed"
    }
    finally {
        if ($null -ne $locked) { $locked.Dispose() }
        if ($null -ne $child) {
            if (-not $child.HasExited) { $child.Kill(); $null = $child.WaitForExit(5000) }
            $child.Dispose()
        }
        if ([IO.File]::Exists($journal)) { [IO.File]::Delete($journal) }
        if ([IO.File]::Exists($residue)) { [IO.File]::Delete($residue) }
        if ([IO.Directory]::Exists($control)) { [IO.Directory]::Delete($control) }
        if ([IO.Directory]::Exists($fixture)) { [IO.Directory]::Delete($fixture) }
    }
}
Get-FileHash -LiteralPath $runner, "$out\Gate01BProbe.exe", "$PSScriptRoot\Gate01BPaths.cs" |
    ForEach-Object { "$($_.Hash) $($_.Path)" }
