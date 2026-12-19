param(
    [Parameter(Mandatory = $true)]
    [ValidateSet('Preflight','Run','StandardProbe','CleanupOnly')]
    [string]$Mode
)
$ErrorActionPreference = 'Stop'
$root = 'C:\Program Files\NucTechGateValidation'
$exe = Join-Path $root 'GateServiceProbe.exe'
$marker = Join-Path $root '.nuctech-gate01'
$sourceHash = 'D6A0098FBF417F4F089B78E8801427F24268FB4D4BD218BBE55CD5F59894264C'
$sc = 'C:\Windows\System32\sc.exe'
$compiler = 'C:\Windows\Microsoft.NET\Framework64\v4.0.30319\csc.exe'
$names = @('NucGateOriginal_20261120','NucGatePdf_20261120')
$roles = @('original','pdf')
$items = @('store.txt','meta.db','meta.db-wal','meta.db-shm','audit.txt','temp.txt','backup.bin','key.bin')
$administrators = 'S-1-5-32-544'
$system = 'S-1-5-18'

function Invoke-NativeProbe([string]$Program, [string]$Arguments, [int]$TimeoutMs = 5000) {
    $info = [Diagnostics.ProcessStartInfo]::new($Program, $Arguments)
    $info.UseShellExecute = $false
    $info.CreateNoWindow = $true
    $info.RedirectStandardOutput = $true
    $info.RedirectStandardError = $true
    $process = [Diagnostics.Process]::Start($info)
    try {
        $out = $process.StandardOutput.ReadToEndAsync()
        $err = $process.StandardError.ReadToEndAsync()
        if (-not $process.WaitForExit($TimeoutMs)) { throw "Timed out: $Program $Arguments" }
        if (-not $out.Wait(1000) -or -not $err.Wait(1000)) { throw "Output timed out: $Program" }
        [pscustomobject]@{ Code = $process.ExitCode; Output = $out.Result + $err.Result }
    } finally {
        try { if (-not $process.HasExited) { $process.Kill(); $null = $process.WaitForExit(1000) } }
        finally { $process.Dispose() }
    }
}
function Require-Native($Result) {
    if ($Result.Output.Trim()) { Write-Host $Result.Output.Trim() }
    if ($Result.Code -ne 0) { throw "Native exit code $($Result.Code)" }
}
function Image-Path([string]$Name, [string]$Role) {
    '"{0}" {1} "{2}" {3}' -f $exe,$Name,$root,$Role
}
function Create-Arguments([string]$Name, [string]$Role) {
    $image = (Image-Path $Name $Role).Replace('"','\"')
    'create {0} binPath= "{1}" type= own start= demand obj= "NT SERVICE\{0}"' -f $Name,$image
}
function Get-Existing([string]$Path) {
    try { Get-Item -LiteralPath $Path -Force -ErrorAction Stop }
    catch [System.Management.Automation.ItemNotFoundException] { $null }
}
function Assert-Plain([string]$Path, [bool]$Directory) {
    $item = Get-Item -LiteralPath $Path -Force
    if ($item.PSIsContainer -ne $Directory -or ($item.Attributes -band [IO.FileAttributes]::ReparsePoint)) {
        throw "Unexpected object type: $Path"
    }
}
function Assert-ProtectedParent {
    $parent = 'C:\Program Files'
    Assert-Plain $parent $true
    $acl = Get-Acl -LiteralPath $parent
    $installer = 'S-1-5-80-956008885-3418522649-1831038044-1853292631-2271478464'
    if ($acl.GetOwner([Security.Principal.SecurityIdentifier]).Value -notin $administrators,$system,$installer) {
        throw 'Unexpected Program Files owner'
    }
    # Include explicit data/attribute/delete/ACL rights and the GENERIC_WRITE/GENERIC_ALL masks.
    foreach ($rule in $acl.GetAccessRules($true,$true,[Security.Principal.SecurityIdentifier])) {
        if ($rule.AccessControlType -eq 'Allow' -and $rule.IdentityReference.Value -notin $administrators,$system,$installer -and
            -not ($rule.IdentityReference.Value -eq 'S-1-3-0' -and ($rule.PropagationFlags -band 2)) -and
            (([int]$rule.FileSystemRights) -band 0x500D0156)) {
            throw "Unexpected write-capable Program Files ACE: $($rule.IdentityReference)"
        }
    }
    Write-Host "PARENT ACL $parent $($acl.Sddl)"
}
function Show-Status([string]$Stage) {
    $codes = @()
    foreach ($name in $names) {
        $result = Invoke-NativeProbe $sc "query $name"
        Write-Host "$Stage $name exit=$($result.Code)"
        $codes += $result.Code
    }
    $present = $null -ne (Get-Existing $root)
    Write-Host "$Stage rootExists=$present"
    [pscustomobject]@{ ServiceCodes = $codes; RootExists = $present }
}
function New-GateAcl([bool]$Directory, [hashtable]$AdditionalRights = @{}, [bool]$InheritAdmin = $false) {
    $acl = if ($Directory) { [Security.AccessControl.DirectorySecurity]::new() } else { [Security.AccessControl.FileSecurity]::new() }
    $acl.SetAccessRuleProtection($true, $false)
    $acl.SetOwner([Security.Principal.SecurityIdentifier]::new($administrators))
    $inherit = if ($InheritAdmin) { 'ContainerInherit, ObjectInherit' } else { 'None' }
    foreach ($sid in @($administrators,$system)) {
        $acl.AddAccessRule([Security.AccessControl.FileSystemAccessRule]::new(
            [Security.Principal.SecurityIdentifier]::new($sid), 'FullControl', $inherit, 'None', 'Allow'))
    }
    foreach ($sid in $AdditionalRights.Keys) {
        $acl.AddAccessRule([Security.AccessControl.FileSystemAccessRule]::new(
            [Security.Principal.SecurityIdentifier]::new($sid), $AdditionalRights[$sid], 'Allow'))
    }
    $acl
}
function Rule-Signature($Acl) {
    $Acl.GetAccessRules($true,$true,[Security.Principal.SecurityIdentifier]) | ForEach-Object {
        '{0}:{1}:{2}:{3}:{4}:{5}' -f $_.IdentityReference.Value,([int]$_.FileSystemRights),$_.AccessControlType,$_.InheritanceFlags,$_.PropagationFlags,$_.IsInherited
    } | Sort-Object
}
function Assert-GateAcl([string]$Path, $Expected) {
    $actual = Get-Acl -LiteralPath $Path
    Write-Host "ACL $Path $($actual.Sddl)"
    if (-not $actual.AreAccessRulesProtected -or $actual.GetOwner([Security.Principal.SecurityIdentifier]).Value -ne $administrators -or
        (@(Rule-Signature $actual) -join '|') -ne (@(Rule-Signature $Expected) -join '|')) {
        throw "Unexpected ACL: $Path"
    }
}
function Set-GateAcl([string]$Path, $Acl) {
    if ($Acl -is [Security.AccessControl.DirectorySecurity]) { [IO.Directory]::SetAccessControl($Path,$Acl) }
    else { [IO.File]::SetAccessControl($Path,$Acl) }
    Assert-GateAcl $Path $Acl
}
function Assert-ServiceConfig([string]$Name, [string]$Role) {
    $entry = Get-ItemProperty -LiteralPath "HKLM:\SYSTEM\CurrentControlSet\Services\$Name"
    if ($entry.ImagePath -cne (Image-Path $Name $Role) -or $entry.ObjectName -ine "NT SERVICE\$Name" -or
        $entry.Type -ne 16 -or $entry.Start -ne 3) {
        throw "Unexpected SCM service configuration: $Name"
    }
}
function Wait-ForDeletion([string]$Name, [int]$TimeoutMs = 30000) {
    $clock = [Diagnostics.Stopwatch]::StartNew()
    do {
        $remaining = $TimeoutMs - [int]$clock.ElapsedMilliseconds
        if ($remaining -le 0) { break }
        $query = Invoke-NativeProbe $sc "query $Name" ([Math]::Min(2000,$remaining))
        if ($query.Code -eq 1060) { Write-Host "Deleted $Name (1060)"; return }
        if ($query.Code -notin 0,1072) { throw "Deletion query failed: $Name exit=$($query.Code)" }
        Start-Sleep -Milliseconds 250
    } while ($clock.ElapsedMilliseconds -lt $TimeoutMs)
    throw "SCM deletion deadline elapsed: $Name"
}
function Remove-TestService([string]$Name, [string]$Role) {
    $query = Invoke-NativeProbe $sc "query $Name"
    if ($query.Code -eq 1060) { return }
    if ($query.Code -eq 1072) { Wait-ForDeletion $Name; return }
    if ($query.Code -ne 0) { throw "Unexpected SCM query result: $Name ($($query.Code))" }
    Assert-ServiceConfig $Name $Role
    $svc = Get-Service -Name $Name
    try {
        if ($svc.Status -ne 'Stopped') {
            $stop = Invoke-NativeProbe $sc "stop $Name"
            if ($stop.Code -notin 0,1062) { Require-Native $stop }
            $svc.WaitForStatus('Stopped',[TimeSpan]::FromSeconds(15))
        }
    } finally { $svc.Dispose() }
    $delete = Invoke-NativeProbe $sc "delete $Name"
    if ($delete.Code -notin 0,1072,1060) { Require-Native $delete }
    Wait-ForDeletion $Name
}
function Remove-TestRoot {
    if ($null -eq (Get-Existing $root)) { return }
    Assert-Plain $root $true
    if ((Resolve-Path -LiteralPath $root).ProviderPath -cne $root) { throw 'Unexpected root path' }
    $dirs = [Collections.Generic.Queue[string]]::new()
    $dirs.Enqueue($root)
    while ($dirs.Count) {
        foreach ($item in Get-ChildItem -LiteralPath ($dirs.Dequeue()) -Force) {
            if ($item.Attributes -band [IO.FileAttributes]::ReparsePoint) { throw "Reparse point remains: $($item.FullName)" }
            if ($item.PSIsContainer) { $dirs.Enqueue($item.FullName) }
        }
    }
    Remove-Item -LiteralPath $root -Recurse -Force
}
function Invoke-Rollback([bool]$OwnedRoot, [string[]]$Attempted = @()) {
    $issues = [Collections.Generic.List[string]]::new()
    if ($OwnedRoot) {
        for ($i = 0; $i -lt $names.Count; $i++) {
            if ($names[$i] -notin $Attempted) { continue }
            try { Remove-TestService $names[$i] $roles[$i] }
            catch { $issues.Add($_.Exception.Message) }
        }
        if ($issues.Count -eq 0) {
            try {
                foreach ($name in $names) {
                    if ((Invoke-NativeProbe $sc "query $name").Code -ne 1060) { throw "Service still present or unverified: $name" }
                }
                Remove-TestRoot
            } catch { $issues.Add($_.Exception.Message) }
        }
    }
    try {
        $final = Show-Status 'AFTER'
        if ($final.RootExists -or @($final.ServiceCodes | Where-Object { $_ -ne 1060 }).Count) {
            $issues.Add('Residual SCM registration or directory, or existence could not be verified.')
        }
    } catch { $issues.Add($_.Exception.Message) }
    if ($issues.Count) { throw ('ROLLBACK INCOMPLETE: ' + ($issues -join ' / ')) }
    Write-Host 'ROLLBACK VERIFIED: both service queries 1060; directory absent'
}
function Wait-ServiceStatus([string]$Name, [string]$Status) {
    $svc = Get-Service -Name $Name
    try { $svc.WaitForStatus($Status,[TimeSpan]::FromSeconds(15)) } finally { $svc.Dispose() }
}
function Assert-ProbeMatrix([string]$Role, [string]$Sid, [string[]]$Lines) {
    foreach ($line in $Lines) { Write-Host "$Role $line" }
    if ($Lines.Count -eq 0 -or $Lines[0] -notlike 'Start UTC *') { throw "Missing start marker: $Role" }
    $cycles = @(($Lines -join "`n") -split '(?m)(?=^Start UTC )' | Where-Object { $_ })
    if ($cycles.Count -ne 2) { throw "Expected two start cycles: $Role" }
    for ($i = 0; $i -lt $cycles.Count; $i++) {
        $cycleLines = $cycles[$i] -split "`n"
        if (@($cycleLines | Where-Object { $_ -ceq "User SID $Sid" }).Count -ne 1) {
            throw "Different account in cycle $($i+1): $Role"
        }
        foreach ($target in $roles) {
            $result = if ($target -eq $Role) { 'ALLOWED' } else { 'DENIED' }
            foreach ($item in $items) {
                if (@($cycleLines | Where-Object { $_ -ceq "$target/$item READ=$result WRITE=$result" }).Count -ne 1) {
                    throw "Unexpected access for $Role to $target/$item in cycle $($i+1)"
                }
            }
        }
    }
}
function Standard-Access([string]$Path, [IO.FileAccess]$Access) {
    try {
        $stream = [IO.File]::Open($Path,[IO.FileMode]::Open,$Access)
        $stream.Dispose()
        'ALLOWED'
    } catch {
        $errorCause = $_.Exception.GetBaseException()
        if ($errorCause -is [UnauthorizedAccessException] -and
            $errorCause.HResult -eq -2147024891 -and -not [IO.Directory]::Exists($Path)) { 'DENIED' }
        else { 'ERROR {0} 0x{1:X8}' -f $errorCause.GetType().Name,$errorCause.HResult }
    }
}

if ($Mode -eq 'StandardProbe') {
    $identity = [Security.Principal.WindowsIdentity]::GetCurrent()
    if ($identity.User.Value -in $administrators,$system -or
        $administrators -in @($identity.Groups | ForEach-Object Value)) {
        throw 'Use an existing standard user without an Administrators SID in the token'
    }
    Write-Host "Standard user SID $($identity.User.Value) UTC $([DateTime]::UtcNow.ToString('o'))"
    $targets = @($exe)
    foreach ($role in $roles) { foreach ($item in $items) { $targets += Join-Path $root "$role\$item" } }
    $errors = 0
    foreach ($path in $targets) {
        foreach ($access in 'Read','Write') {
            $result = Standard-Access $path $access
            Write-Host "$path $access $result"
            if ($result -ne 'DENIED') { $errors++ }
        }
    }
    if ($errors) { throw "Standard probe invalid or access breach: $errors results" }
    Write-Host 'STANDARD DENIALS VERIFIED; correlate timestamp with administrator fixture verification'
    return
}

Assert-ProtectedParent
$before = Show-Status 'BEFORE'
if ($Mode -eq 'Preflight') { return }
$admin = [Security.Principal.WindowsPrincipal]::new([Security.Principal.WindowsIdentity]::GetCurrent())
if (-not $admin.IsInRole([Security.Principal.WindowsBuiltInRole]::Administrator)) { throw 'Elevated administrator required' }
if ($Mode -eq 'CleanupOnly') {
    if (-not $before.RootExists -and @($before.ServiceCodes | Where-Object { $_ -ne 1060 }).Count -eq 0) {
        Invoke-Rollback $false
        return
    }
    Assert-Plain $root $true
    Assert-Plain $marker $false
    if ((Get-Acl -LiteralPath $root).GetOwner([Security.Principal.SecurityIdentifier]).Value -ne $administrators -or
        [IO.File]::ReadAllText($marker) -cne $sourceHash) { throw 'Trial ownership cannot be established; preserve residual state' }
    Invoke-Rollback $true $names
    return
}
if ($before.RootExists -or @($before.ServiceCodes | Where-Object { $_ -ne 1060 }).Count) { throw 'Pre-existing or unverified resources; nothing changed' }
$createdRoot = $false
$attempted = [Collections.Generic.List[string]]::new()
try {
    $initialAcl = New-GateAcl $true @{} $true
    # New-Item without Force refuses an existing directory. The parent is administrator-protected.
    $null = New-Item -Path $root -ItemType Directory
    $createdRoot = $true
    Assert-Plain $root $true
    Set-GateAcl $root $initialAcl
    [IO.File]::WriteAllText($marker, $sourceHash)
    $src = Join-Path $root 'GateServiceProbe.cs'
    Copy-Item -LiteralPath (Join-Path $PSScriptRoot 'GateServiceProbe.cs') -Destination $src
    if ((Get-FileHash -LiteralPath $src).Hash -cne $sourceHash) { throw 'Probe source mismatch' }
    Require-Native (Invoke-NativeProbe $compiler ('/nologo /r:System.ServiceProcess.dll /out:"{0}" "{1}"' -f $exe,$src) 15000)
    Remove-Item -LiteralPath $src
    $sids = @{}
    for ($i = 0; $i -lt $names.Count; $i++) {
        $name = $names[$i]
        $role = $roles[$i]
        $attempted.Add($name)
        $create = Invoke-NativeProbe $sc (Create-Arguments $name $role)
        if ($create.Code -in 1072,1073,1078) { $null = $attempted.Remove($name) }
        Require-Native $create
        Assert-ServiceConfig $name $role
        Require-Native (Invoke-NativeProbe $sc "sidtype $name unrestricted")
        Require-Native (Invoke-NativeProbe $sc "qsidtype $name")
        if ((Get-ItemProperty -LiteralPath "HKLM:\SYSTEM\CurrentControlSet\Services\$name").ServiceSidType -ne 1) {
            throw "Service SID configuration mismatch: $name"
        }
        $sids[$role] = ([Security.Principal.NTAccount]::new("NT SERVICE\$name")).Translate([Security.Principal.SecurityIdentifier]).Value
    }
    if ($sids.original -eq $sids.pdf) { throw 'Service account SIDs are identical' }
    $traverse = @{}
    $execute = @{}
    foreach ($sid in $sids.Values) { $traverse[$sid] = 'Traverse, ReadAttributes'; $execute[$sid] = 'ReadAndExecute' }
    $rootAcl = New-GateAcl $true $traverse $true
    $exeAcl = New-GateAcl $false $execute
    $dataAcls = @{}
    Set-GateAcl $root $rootAcl
    Set-GateAcl $exe $exeAcl
    foreach ($role in $roles) {
        $sid = $sids[$role]
        $dir = Join-Path $root $role
        $null = [IO.Directory]::CreateDirectory($dir)
        $dataAcls[$dir] = New-GateAcl $true @{$sid='Traverse, ReadAttributes'} $true
        Set-GateAcl $dir $dataAcls[$dir]
        foreach ($item in $items) {
            $path = Join-Path $dir $item
            [IO.File]::WriteAllText($path,'SYNTHETIC')
            $dataAcls[$path] = New-GateAcl $false @{$sid='Read, Write'}
            Set-GateAcl $path $dataAcls[$path]
        }
        $log = Join-Path $dir 'result.log'
        [IO.File]::WriteAllText($log,'')
        $dataAcls[$log] = New-GateAcl $false @{$sid='AppendData, ReadAttributes'}
        Set-GateAcl $log $dataAcls[$log]
    }
    foreach ($cycle in 1,2) {
        foreach ($name in $names) {
            Require-Native (Invoke-NativeProbe $sc "start $name" 20000)
            Wait-ServiceStatus $name 'Running'
        }
        foreach ($name in $names) {
            Require-Native (Invoke-NativeProbe $sc "stop $name")
            Wait-ServiceStatus $name 'Stopped'
        }
    }
    foreach ($role in $roles) {
        Assert-ProbeMatrix $role $sids[$role] @(Get-Content -LiteralPath (Join-Path $root "$role\result.log"))
    }
    Write-Host "STANDARD_PROBE_WINDOW OPEN UTC $([DateTime]::UtcNow.ToString('o')); 60 seconds"
    Start-Sleep -Seconds 60
    Write-Host "STANDARD_PROBE_WINDOW CLOSED UTC $([DateTime]::UtcNow.ToString('o'))"
    foreach ($role in $roles) {
        foreach ($item in $items) { Assert-Plain (Join-Path $root "$role\$item") $false }
    }
    Assert-GateAcl $root $rootAcl
    Assert-GateAcl $exe $exeAcl
    foreach ($path in $dataAcls.Keys) { Assert-GateAcl $path $dataAcls[$path] }
    Write-Host 'Standard user evidence must be evaluated separately'
} finally {
    Invoke-Rollback $createdRoot $attempted.ToArray()
}
