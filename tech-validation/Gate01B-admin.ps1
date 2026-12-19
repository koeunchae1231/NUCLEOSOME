[CmdletBinding()]
param(
    [Parameter(Mandatory)][ValidatePattern('^[A-Fa-f0-9]{64}$')][string]$ProbeHash,
    [Parameter(Mandatory)][ValidatePattern('^[A-Fa-f0-9]{64}$')][string]$PathHelperHash,
    [ValidatePattern('^S-1-5-21-(?:[0-9]+-){3}[0-9]+$')][string]$StandardSid,
    [ValidatePattern('^[a-fA-F0-9]{32}$')][string]$RecoveryRunId,
    [ValidatePattern('^[a-fA-F0-9]{8}:[a-fA-F0-9]{16}$')][string]$RecoveryRootId
)
Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'
if (-not [Environment]::Is64BitProcess -or
    -not ([Security.Principal.WindowsPrincipal]::new([Security.Principal.WindowsIdentity]::GetCurrent())).IsInRole(
        [Security.Principal.WindowsBuiltInRole]::Administrator)) { throw 'An already elevated x64 shell is required' }

$parent = 'C:\Program Files'
$root = Join-Path $parent 'NucTechGate01B_20261123'
$names = [ordered]@{original='NucGate01BOriginal_20261123'; pdf='NucGate01BPdf_20261123'}
$source = Join-Path $PSScriptRoot '..\target\verification\gate-01b\Gate01BProbe.exe'
$helper = Join-Path $PSScriptRoot 'Gate01BPaths.cs'
$exe = Join-Path $root 'bin\Gate01BProbe.exe'
$journal = Join-Path $root 'control\journal.txt'
$runId = [Guid]::NewGuid().ToString('N')
$system = [Environment]::SystemDirectory
$sc = Join-Path $system 'sc.exe'
$images = @{}
$owned = @{}
$started = @{}
$fixtures = @{}
$rootHandle = $null
$parentHandle = $null
$rootId = $null
$commandUnknown = $false
$cleanupAuthorized = $true
$standardAccepted = $false
$serviceChecksComplete = $false
$rollbackConfirmed = $false
if ([bool]$RecoveryRunId -ne [bool]$RecoveryRootId) { throw 'Recovery requires both the run ID and root ID' }
if ($RecoveryRunId) {
    $runId = $RecoveryRunId.ToLowerInvariant()
    $cleanupAuthorized = $false
}
elseif (-not $StandardSid) {
    throw 'The comparison user SID is required'
}

function Hash-Bytes([byte[]]$bytes) {
    $sha = [Security.Cryptography.SHA256]::Create()
    try { [BitConverter]::ToString($sha.ComputeHash($bytes)).Replace('-','') }
    finally { $sha.Dispose() }
}

function Invoke-Sc([string]$arguments) {
    $info = [Diagnostics.ProcessStartInfo]::new($sc, $arguments)
    $info.UseShellExecute = $false
    $info.RedirectStandardOutput = $true
    $info.RedirectStandardError = $true
    $process = [Diagnostics.Process]::Start($info)
    try {
        $stdout = $process.StandardOutput.ReadToEndAsync()
        $stderr = $process.StandardError.ReadToEndAsync()
        if (-not $process.WaitForExit(10000)) {
            $script:commandUnknown = $true
            throw "SCM call exceeded its deadline. Reconcile manually: $arguments"
        }
        $output = $stdout.GetAwaiter().GetResult() + $stderr.GetAwaiter().GetResult()
        Write-Host "SCM $arguments -> $($process.ExitCode) $output"
        [pscustomobject]@{Code=$process.ExitCode; Text=$output}
    }
    finally { $process.Dispose() }
}
function Require-Sc([string]$arguments) {
    $result = Invoke-Sc $arguments
    if ($result.Code) { throw "SCM failure $($result.Code): $arguments" }
    $result
}
function Record([string]$line) {
    $file = [IO.FileStream]::new($journal, [IO.FileMode]::Append, [IO.FileAccess]::Write, [IO.FileShare]::Read)
    try {
        $bytes = [Text.Encoding]::UTF8.GetBytes(([DateTime]::UtcNow.ToString('o') + ' ' + $line + [Environment]::NewLine))
        $file.Write($bytes,0,$bytes.Length)
        $file.Flush($true)
    }
    finally { $file.Dispose() }
}
function Assert-Config([string]$role, [int]$startMode, [bool]$requireSid) {
    $name = $names[$role]
    $cfg = Get-ItemProperty -LiteralPath "HKLM:\SYSTEM\CurrentControlSet\Services\$name"
    if ($cfg.ImagePath -cne $images[$role] -or $cfg.ObjectName -ine "NT SERVICE\$name" -or
        $cfg.Type -ne 16 -or ($startMode -ge 0 -and $cfg.Start -ne $startMode) -or
        ($requireSid -and $cfg.ServiceSidType -ne 1)) { throw "Unexpected configuration for $name" }
}
function Acl-Key($descriptor) {
    $rules = @($descriptor.DiscretionaryAcl | ForEach-Object {
        "$($_.AceType):$($_.AceFlags):$($_.AccessMask):$($_.SecurityIdentifier.Value)"
    } | Sort-Object)
    "$($descriptor.Owner.Value)|$([bool]($descriptor.ControlFlags -band 4096))|$($rules -join ',')"
}
function Assert-Acl([string]$path,[string]$expected) {
    $actual = [Security.AccessControl.RawSecurityDescriptor]::new((Get-Acl -LiteralPath $path).Sddl)
    $target = [Security.AccessControl.RawSecurityDescriptor]::new($expected)
    if ((Acl-Key $actual) -cne (Acl-Key $target)) { throw "ACL mismatch: $path" }
}
function Install-Acl([string]$path,[string]$sddl) {
    $acl = Get-Acl -LiteralPath $path
    $acl.SetSecurityDescriptorSddlForm($sddl, [Security.AccessControl.AccessControlSections]'Owner,Access')
    Set-Acl -LiteralPath $path -AclObject $acl
    Assert-Acl $path $sddl
}
function Wait-Condition([scriptblock]$condition,[string]$label,[int]$seconds) {
    $clock = [Diagnostics.Stopwatch]::StartNew()
    do {
        if (& $condition) { return }
        Start-Sleep -Milliseconds 200
    } while ($clock.Elapsed.TotalSeconds -lt $seconds)
    throw "Deadline: $label"
}
function Get-RecoveryDisposition([string[]]$records,[string]$name,[int]$queryCode) {
    $balanced = @($records -like "start intent $name").Count -eq @($records -like "stopped $name").Count
    if ($queryCode -eq 1060 -and $balanced) { return 'Absent' }
    if ($queryCode -eq 0 -and $records -contains "created $name") {
        if ($balanced) { return 'InspectStoppedOrLive' }
        return 'RequireAttestedLiveProcess'
    }
    throw "Cannot attest recovery state: $name / SCM=$queryCode"
}
function Read-RecoveryRecords([string]$path,[string]$header,[scriptblock]$checkProtection) {
    $pin = [Gate01BPaths]::Pin($path,$false)
    try {
        & $checkProtection $path
        $bytes = [IO.File]::ReadAllBytes($path)
        if ($bytes.Length -eq 0 -or $bytes.Length -gt 65536 -or $bytes[-1] -ne 10) {
            throw 'Missing or incomplete recovery journal'
        }
        $lines = [Text.UTF8Encoding]::new($false,$true).GetString($bytes) -split '\r?\n'
        $records = @(foreach ($line in $lines[0..($lines.Count - 2)]) {
            if ($line -cnotmatch '^\S+ (.+)$') { throw 'Malformed recovery journal record' }
            $Matches[1]
        })
        if ($records.Count -lt 1 -or $records[0] -cne $header) { throw 'Recovery header mismatch' }
        $records
    }
    finally { $pin.Dispose() }
}
function Assert-StandardEvidence([string]$line,[string]$id,[string]$sid,[DateTime]$opened,[DateTime]$closed) {
    $fields = $line.Split('|')
    $expected = @(
        foreach ($name in 'NucGate01BOriginal_20261123','NucGate01BPdf_20261123') {
            foreach ($mask in 2,16,32,65536,262144,524288) { "scm $name mask=$mask win32=5" }
        }
        foreach ($server in 'original','pdf') { "pipe $server win32=5" }
        foreach ($path in 'bin\Gate01BProbe.exe','original\ready','pdf\ready') {
            foreach ($mask in '80000000','40000000','10000') { "file $path mask=$mask win32=5" }
        }
    )
    if ($fields.Count -ne (4 + $expected.Count) -or $fields[0] -cne 'G01B1' -or
        $fields[1] -cne $id -or $fields[2] -cne $sid) { throw 'Missing or mismatched standard evidence' }
    $stamp = [datetime]::ParseExact($fields[3],'o',[Globalization.CultureInfo]::InvariantCulture,
        [Globalization.DateTimeStyles]::RoundtripKind)
    if ($stamp.Kind -ne [DateTimeKind]::Utc -or $stamp -lt $opened -or $stamp -gt $closed) {
        throw 'Standard evidence is outside this observation window'
    }
    for ($index = 0; $index -lt $expected.Count; $index++) {
        if ($fields[$index+4] -cne $expected[$index]) { throw "Standard control missing or failed: $($expected[$index])" }
    }
}
function Read-StandardEvidence([string]$directory,[string]$id,[string]$sid,[int]$seconds) {
    $clock = [Diagnostics.Stopwatch]::StartNew()
    while ($clock.Elapsed.TotalSeconds -lt $seconds) {
        try {
            $line = [Gate01BPaths]::ReadEvidence($directory,$id,$sid)
        }
        catch {
            $cause = $_.Exception.GetBaseException()
            if ($cause -isnot [ComponentModel.Win32Exception] -or $cause.NativeErrorCode -notin @(2,32)) { throw }
            Start-Sleep -Milliseconds 200
            continue
        }
        if ($clock.Elapsed.TotalSeconds -lt $seconds) { return $line }
        break
    }
    throw 'Standard evidence deadline expired'
}
function Assert-RecoveryClear([scriptblock]$query,[string[]]$serviceNames) {
    foreach ($name in $serviceNames) {
        if ((& $query $name) -ne 1060) { throw "Residual or unverified service: $name" }
    }
}
function Start-Probe([string]$role) {
    $name = $names[$role]
    Record "start intent $name"
    $started[$role] = $null
    $null = Require-Sc "start $name"
    $service = Get-CimInstance Win32_Service -Filter "Name='$name'" -OperationTimeoutSec 5
    if (-not $service.ProcessId) { throw "No service PID: $name" }
    $process = [Diagnostics.Process]::GetProcessById($service.ProcessId)
    $null = $process.Handle
    if ($process.MainModule.FileName -ine $exe) {
        $process.Dispose()
        throw "Unexpected process image: $name"
    }
    $started[$role] = $process
    Record "started $name PID=$($process.Id) UTC=$($process.StartTime.ToUniversalTime().ToString('o'))"
}
function Stop-Probe([string]$role) {
    if (-not $started.ContainsKey($role)) { return }
    $process = $started[$role]
    if ($null -eq $process) { throw "Unknown start outcome: $role" }
    $name = $names[$role]
    Assert-Config $role -1 $false
    $service = Get-CimInstance Win32_Service -Filter "Name='$name'" -OperationTimeoutSec 5
    if ($service.ProcessId -and $service.ProcessId -ne $process.Id) { throw "Unexpected PID: $name" }
    $result = Invoke-Sc "stop $name"
    if ($result.Code -notin @(0,1062)) { throw "Stop failed: $name" }
    Wait-Condition { $process.HasExited -and (Get-CimInstance Win32_Service -Filter "Name='$name'" -OperationTimeoutSec 5).State -eq 'Stopped' } $name 30
    Record "stopped $name"
    $process.Dispose()
    $started.Remove($role)
}

try {
    $helperBytes = [IO.File]::ReadAllBytes([IO.Path]::GetFullPath($helper))
    $probeBytes = [IO.File]::ReadAllBytes([IO.Path]::GetFullPath($source))
    if ((Hash-Bytes $helperBytes) -ne $PathHelperHash -or (Hash-Bytes $probeBytes) -ne $ProbeHash) { throw 'Hash mismatch' }
    if ('Gate01BPaths' -as [type]) { throw 'Use a fresh PowerShell process' }
    Add-Type -TypeDefinition ([Text.Encoding]::UTF8.GetString($helperBytes).TrimStart([char]0xFEFF))
    $parentHandle = [Gate01BPaths]::Pin($parent,$false)
    $parentAcl = Get-Acl -LiteralPath $parent
    $trusted = @('S-1-5-18','S-1-5-32-544','S-1-5-80-956008885-3418522649-1831038044-1853292631-2271478464')
    if ($parentAcl.GetOwner([Security.Principal.SecurityIdentifier]).Value -notin $trusted) { throw 'Unexpected parent owner' }
    foreach ($ace in $parentAcl.GetAccessRules($true,$true,[Security.Principal.SecurityIdentifier])) {
        if ($ace.AccessControlType -eq 'Allow' -and -not ($ace.PropagationFlags -band 2) -and
            ($ace.FileSystemRights -band 0xD0040) -and $ace.IdentityReference.Value -notin $trusted) {
            throw 'Unexpected parent delete-child or ACL authority'
        }
    }
    $adminTree = '(A;OICI;FA;;;SY)(A;OICI;FA;;;BA)'
    $adminLeaf = '(A;;FA;;;SY)(A;;FA;;;BA)'
    $admin = "O:BAD:P$adminTree"
    if ($RecoveryRunId) {
        $rootHandle = [Gate01BPaths]::Pin($root,$true)
        $rootId = [Gate01BPaths]::Id($rootHandle)
        if ($rootId -ne $RecoveryRootId) { throw 'Recovery root ID mismatch' }
        $control = Split-Path $journal
        $controlPin = [Gate01BPaths]::Pin($control,$false)
        try {
            Assert-Acl $control $admin
            $records = @(Read-RecoveryRecords $journal "run=$runId root=$root rootId=$rootId probeHash=$ProbeHash" {
                param($journalPath)
                $journalAcl = Get-Acl -LiteralPath $journalPath
                if ($journalAcl.GetOwner([Security.Principal.SecurityIdentifier]).Value -notin @($trusted[0],$trusted[1]) -and
                    $journalAcl.GetOwner([Security.Principal.SecurityIdentifier]).Value -ne
                    [Security.Principal.WindowsIdentity]::GetCurrent().User.Value) { throw 'Unexpected journal owner' }
                $journalRules = @($journalAcl.GetAccessRules($true,$true,[Security.Principal.SecurityIdentifier]))
                if ($journalRules.Count -ne 2 -or @($journalRules | Where-Object {
                    $_.IdentityReference.Value -notin @($trusted[0],$trusted[1])
                }).Count) { throw 'Unexpected journal ACL' }
            })
        }
        finally { $controlPin.Dispose() }
        foreach ($role in $names.Keys) {
            $name = $names[$role]
            $status = Invoke-Sc "query $name"
            $disposition = Get-RecoveryDisposition $records $name $status.Code
            if ($disposition -eq 'Absent') { continue }
            $images[$role] = '"{0}" --service {1} --role {2} --root "{3}" --run-id {4}' -f $exe,$name,$role,$root,$runId
            if ($records -notcontains "create intent name=$name image=$($images[$role])") { throw "Unverified image intent: $name" }
            Assert-Config $role -1 $false
            $service = Get-CimInstance Win32_Service -Filter "Name='$name'" -OperationTimeoutSec 5
            if ($service.State -ne 'Stopped' -or $service.ProcessId) {
                $process = [Diagnostics.Process]::GetProcessById($service.ProcessId)
                try {
                    $null = $process.Handle
                    $startRecord = "started $name PID=$($process.Id) UTC=$($process.StartTime.ToUniversalTime().ToString('o'))"
                    if ($process.MainModule.FileName -ine $exe -or $records -notcontains $startRecord) {
                        throw "Unverified recovery process: $name"
                    }
                    $started[$role] = $process
                }
                catch { $process.Dispose(); throw }
            } elseif ($disposition -eq 'RequireAttestedLiveProcess') {
                throw "No recorded process-exit confirmation: $name"
            }
            $owned[$role] = $true
        }
        $cleanupAuthorized = $true
        return
    }
    foreach ($name in $names.Values) {
        if ((Invoke-Sc "query $name").Code -ne 1060) { throw "Service name unavailable: $name" }
    }
    [Gate01BPaths]::Make($root,$admin)
    $rootHandle = [Gate01BPaths]::Pin($root,$true)
    $rootId = [Gate01BPaths]::Id($rootHandle)
    Assert-Acl $root $admin
    [Gate01BPaths]::Make((Split-Path $journal),$admin)
    Assert-Acl (Split-Path $journal) $admin
    Record "run=$runId root=$root rootId=$rootId probeHash=$ProbeHash"
    Write-Host "Recovery identifiers: run=$runId rootId=$rootId"
    $sids = @{}
    foreach ($role in $names.Keys) {
        $name = $names[$role]
        $images[$role] = '"{0}" --service {1} --role {2} --root "{3}" --run-id {4}' -f $exe,$name,$role,$root,$runId
        $escaped = $images[$role].Replace('"','\"')
        Record "create intent name=$name image=$($images[$role])"
        $null = Require-Sc ('create {0} type= own start= disabled obj= "NT SERVICE\{0}" binPath= "{1}"' -f $name,$escaped)
        $owned[$role] = $true
        Record "created $name"
        Assert-Config $role 4 $false
        $null = Require-Sc "sidtype $name unrestricted"
        Assert-Config $role 4 $true
        $security = Require-Sc "sdshow $name"
        $sddlLines = @($security.Text -split '\r?\n' | Where-Object { $_ -match '^(D:|O:|G:)' })
        if ($sddlLines.Count -ne 1) { throw "SCM DACL unavailable: $name" }
        $serviceSd = [Security.AccessControl.RawSecurityDescriptor]::new($sddlLines[0])
        if ($null -eq $serviceSd.DiscretionaryAcl) { throw "Null SCM DACL: $name" }
        foreach ($rule in $serviceSd.DiscretionaryAcl) {
            if ($rule.AceType -eq 'AccessDenied') { continue }
            if ($rule.AceType -ne 'AccessAllowed' -or
                (($rule.AccessMask -band 0x700D0032) -and $rule.SecurityIdentifier.Value -notin $trusted)) {
                throw "Unexpected SCM control authority: $name"
            }
        }
        $account = [Security.Principal.NTAccount]::new('NT SERVICE',$name)
        $sid = $account.Translate([Security.Principal.SecurityIdentifier])
        if ($sid.Value -notlike 'S-1-5-80-*' -or $sid.Translate([Security.Principal.NTAccount]).Value -ine $account.Value) {
            throw "Unexpected SID mapping: $name"
        }
        $sids[$role] = $sid.Value
    }
    if ($sids.original -eq $sids.pdf) { throw 'Services share a SID' }
    $traverse = "(A;;0x20;;;$($sids.original))(A;;0x20;;;$($sids.pdf))"
    $bin = Split-Path $exe
    [Gate01BPaths]::Make($bin,"$admin$traverse")
    Assert-Acl $bin "$admin$traverse"
    $file = [IO.FileStream]::new($exe,[IO.FileMode]::CreateNew)
    try { $file.Write($probeBytes,0,$probeBytes.Length); $file.Flush($true) } finally { $file.Dispose() }
    Install-Acl $exe "O:BAD:P$adminLeaf(A;;0x1200A9;;;$($sids.original))(A;;0x1200A9;;;$($sids.pdf))"
    foreach ($role in $names.Keys) {
        $sid = $sids[$role]
        $fixtures[$role] = Join-Path $root $role
        $sddl = "$admin(A;;0x1201BF;;;$sid)(A;OICIIO;0x1301BF;;;$sid)(A;OICIIO;RC;;;OW)"
        [Gate01BPaths]::Make($fixtures[$role],$sddl)
        Assert-Acl $fixtures[$role] $sddl
    }
    Install-Acl $root "$admin$traverse"
    if ((Get-FileHash -LiteralPath $exe -Algorithm SHA256).Hash -ne $ProbeHash) { throw 'Installed hash mismatch' }
    foreach ($role in $names.Keys) {
        $null = Require-Sc "config $($names[$role]) start= demand"
        Assert-Config $role 3 $true
    }
    foreach ($round in 1,2) {
        foreach ($role in $names.Keys) { Start-Probe $role }
        foreach ($role in $names.Keys) {
            $dir = $fixtures[$role]
            Wait-Condition { [IO.File]::Exists((Join-Path $dir 'ready')) } "$role ready" 20
            foreach ($db in 'meta.db','meta.db-wal','meta.db-shm') {
                $path = Join-Path $dir $db
                $actual = [Security.AccessControl.RawSecurityDescriptor]::new((Get-Acl -LiteralPath $path).Sddl)
                $sid = $sids[$role]
                $allowed = @($trusted[0], $trusted[1], $sid, 'S-1-3-4')
                $aces = @($actual.DiscretionaryAcl)
                if (($actual.ControlFlags -band 4096) -or $actual.Owner.Value -ne $sid -or $aces.Count -ne 4) {
                    throw "Unexpected SQLite descriptor: $path"
                }
                foreach ($identity in $allowed) {
                    $match = @($aces | Where-Object { $_.SecurityIdentifier.Value -eq $identity })
                    $mask = if ($identity -eq $sid) { 0x1301BF } elseif ($identity -eq 'S-1-3-4') { 0x20000 } else { 0x1F01FF }
                    if ($match.Count -ne 1 -or $match[0].AccessMask -ne $mask -or
                        $match[0].AceType -ne 'AccessAllowed' -or $match[0].AceFlags -ne 'Inherited') {
                        throw "Unexpected SQLite ACE: $path / $identity"
                    }
                }
            }
        }
        if ($round -eq 1) {
            $opened = [DateTime]::UtcNow
            $evidenceDirectory = 'D:\Projects\NUCLEOSOME\target\verification\gate-01b'
            Write-Host "In the non-elevated console run Gate01B-standard.ps1 -RunId $runId"
            Write-Host "Waiting up to 180 seconds for standard-$runId.txt"
            $standardLine = Read-StandardEvidence $evidenceDirectory $runId $StandardSid 180
            Assert-StandardEvidence $standardLine $runId $StandardSid $opened ([DateTime]::UtcNow)
            Record "standard $standardLine"
            Write-Host $standardLine
            $standardAccepted = $true
        }
        foreach ($dir in $fixtures.Values) {
            if ([IO.File]::ReadAllText((Join-Path $dir ready)) -cne $runId) { throw "Wrong run" }
            foreach ($leaf in "meta.db","meta.db-wal","meta.db-shm","key.test","backup.test","log.test","temp.test") {
                if (-not [IO.File]::Exists((Join-Path $dir $leaf))) { throw "BLOCKED missing $leaf" }
                Record "present round=$round dir=$dir leaf=$leaf"
            }
        }
        foreach ($dir in $fixtures.Values) {
            $signal = [IO.File]::Open((Join-Path $dir 'go'),[IO.FileMode]::CreateNew)
            $signal.Dispose()
        }
        foreach ($role in $names.Keys) {
            $dir = $fixtures[$role]
            $log = Join-Path $dir 'result.log'
            Wait-Condition {
                if (-not [IO.File]::Exists($log)) { return $false }
                try { $lines = [IO.File]::ReadAllText($log) } catch [IO.IOException] { return $false }
                if ($lines -match ' FAILED ') { throw $lines }
                $lines -match ' COMPLETE\s'
            } "$role complete" 25
            $lines = [IO.File]::ReadAllText($log)
            if ($lines -notmatch " persisted rows=$round\s") { throw "Unexpected persistence counter: $role" }
            Write-Host $lines
        }
        foreach ($role in $names.Keys) {
            Stop-Probe $role
            foreach ($leaf in 'ready','go','result.log') {
                $path = Join-Path $fixtures[$role] $leaf
                $pin = [Gate01BPaths]::Pin($path,$true)
                try { [Gate01BPaths]::Prune($path,$pin,4) } finally { $pin.Dispose() }
            }
        }
    }
    $serviceChecksComplete = $true
}
finally {
    try {
        if ($null -ne $rootHandle -and $cleanupAuthorized) {
            if ($commandUnknown) { throw "SCM outcome uncertain. Preserve $root for reconciliation." }
            foreach ($role in @('pdf','original')) {
                if ($owned.ContainsKey($role)) {
                    Assert-Config $role -1 $false
                    Stop-Probe $role
                    $null = Require-Sc "delete $($names[$role])"
                }
            }
            foreach ($name in $names.Values) {
                Wait-Condition { (Invoke-Sc "query $name").Code -eq 1060 } "$name deletion" 60
            }
            Assert-RecoveryClear { param($name) (Invoke-Sc "query $name").Code } @($names.Values)
            if ([Gate01BPaths]::Id($rootHandle) -cne $rootId) { throw 'Root ID mismatch' }
            [Gate01BPaths]::Prune($root,$rootHandle,0)
            $rootHandle.Dispose()
            try {
                $unexpected = [Gate01BPaths]::Pin($root,$false)
                $unexpected.Dispose()
                throw 'Test root remains'
            } catch {
                $cause = $_.Exception.GetBaseException()
                if ($cause -isnot [ComponentModel.Win32Exception] -or $cause.NativeErrorCode -ne 2) { throw }
            }
            Write-Host 'Rollback confirmed: services absent, captured processes stopped, root absent'
            $rollbackConfirmed = $true
        }
    }
    finally {
        foreach ($process in $started.Values) { if ($null -ne $process) { $process.Dispose() } }
        if ($null -ne $rootHandle) { $rootHandle.Dispose() }
        if ($null -ne $parentHandle) { $parentHandle.Dispose() }
    }
}
if ($standardAccepted -and $serviceChecksComplete -and $rollbackConfirmed) {
    Write-Host 'GATE-01B candidate PASS: service, standard comparison, and rollback checks completed'
}

