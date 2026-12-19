param([ValidateSet('build','run','smoke','package','package-smoke','release')][string]$Mode='run')
$ErrorActionPreference='Stop'
Set-Location $PSScriptRoot
$jdk = if ($env:JAVA_HOME -and (Test-Path "$env:JAVA_HOME\bin\jpackage.exe")) { $env:JAVA_HOME } else { 'C:\Program Files\Java\jdk-24' }
$dir="$PSScriptRoot\target\desktop"
$app="$dir\app"
$java="$jdk\bin\java.exe"
if($Mode -eq 'build'){
    $offline="$PSScriptRoot\target\verification\apache-maven-3.9.11\bin\mvn.cmd"
    if(Test-Path -LiteralPath $offline){
        & $offline "-Dmaven.repo.local=$PSScriptRoot\target\verification\m2" -B -ntp -o clean package
    }else{
        & mvn -B -ntp clean package
    }
    if($LASTEXITCODE){throw 'Build failed'}
    return
}
if($Mode -eq 'package'){
    & "$jdk\bin\jpackage.exe" --type app-image --name NUCLEOSOME --input $app --dest "$dir\windows" --main-jar nucleosome-1.0.0.jar --main-class com.nucleosome.ui.Launcher --app-version 1.0.0 --vendor NUCLEOSOME --java-options '--enable-native-access=ALL-UNNAMED' --java-options '-Xmx768m' --add-modules 'java.se,jdk.crypto.ec,jdk.unsupported,jdk.charsets,jdk.localedata,jdk.zipfs,jdk.unsupported.desktop,jdk.naming.dns,jdk.security.auth,jdk.management' --jlink-options '--strip-debug --no-header-files --no-man-pages'
    if($LASTEXITCODE){throw 'Package failed'}
    return
}
if($Mode -eq 'release'){
    Add-Type -AssemblyName System.IO.Compression.FileSystem
    $src="$dir\windows\NUCLEOSOME"
    $zip="$PSScriptRoot\NUCLEOSOME-Windows-x64-1.0.0.zip"
    if(!(Test-Path -LiteralPath "$src\NUCLEOSOME.exe")){throw 'Run package first'}
    if(Test-Path -LiteralPath $zip){Remove-Item -LiteralPath $zip}
    Add-Type -AssemblyName System.IO.Compression
    $files=@(Get-ChildItem -LiteralPath $src -Recurse -File)
    # Write entries with '/' separators (ZipFile.CreateFromDirectory on .NET Framework uses '\').
    $stream=[IO.File]::Open($zip,[IO.FileMode]::CreateNew)
    $writer=New-Object IO.Compression.ZipArchive($stream,[IO.Compression.ZipArchiveMode]::Create)
    try{
        foreach($f in $files){
            $name='NUCLEOSOME/'+$f.FullName.Substring($src.Length+1).Replace('\','/')
            [void][IO.Compression.ZipFileExtensions]::CreateEntryFromFile($writer,$f.FullName,$name,[IO.Compression.CompressionLevel]::Optimal)
        }
    }finally{$writer.Dispose();$stream.Dispose()}
    $sha=[Security.Cryptography.SHA256]::Create()
    $archive=[IO.Compression.ZipFile]::OpenRead($zip)
    $matched=0
    try{
        $entries=@{}
        foreach($e in $archive.Entries){if($e.FullName.Contains('\')){throw "Backslash entry $($e.FullName)"};if(!$e.FullName.EndsWith('/')){$entries[$e.FullName]=$e}}
        if($entries.Count -ne $files.Count){throw "Entry count $($entries.Count) <> files $($files.Count)"}
        foreach($f in $files){
            $rel='NUCLEOSOME/'+$f.FullName.Substring($src.Length+1).Replace('\','/')
            $e=$entries[$rel]
            if(!$e){throw "Missing entry $rel"}
            $s=$e.Open()
            try{$inZip=-join ($sha.ComputeHash($s) | ForEach-Object {$_.ToString('X2')})}finally{$s.Dispose()}
            if($inZip -ne (Get-FileHash -Algorithm SHA256 -LiteralPath $f.FullName).Hash){throw "Hash mismatch $rel"}
            $matched++
        }
    }finally{$archive.Dispose()}
    $bytes=($files | Measure-Object -Property Length -Sum).Sum
    $lines=foreach($item in @($zip,"$src\NUCLEOSOME.exe","$src\app\nucleosome-1.0.0.jar")){
        (Get-FileHash -Algorithm SHA256 -LiteralPath $item).Hash+'  '+(Split-Path -Leaf $item)
    }
    [IO.File]::WriteAllLines("$PSScriptRoot\docs\evidence\desktop-hashes.sha256",[string[]]$lines,(New-Object Text.UTF8Encoding $false))
    Write-Output "PASS release ZIP: $matched/$($files.Count) entries SHA-256 match, source $bytes bytes, zip $((Get-Item -LiteralPath $zip).Length) bytes"
    return
}
if($Mode -eq 'run'){
    & $java --enable-native-access=ALL-UNNAMED -Xmx768m -jar "$app\nucleosome-1.0.0.jar"
    if($LASTEXITCODE){throw 'Application failed'}
    return
}
if($Mode -eq 'package-smoke'){
    $java="$dir\windows\NUCLEOSOME\runtime\bin\java.exe"
    $app="$dir\windows\NUCLEOSOME\app"
}
$testDir=Join-Path $dir ("probe-"+[guid]::NewGuid().ToString('N'))
$env:NUC_TEST_PW=[guid]::NewGuid().ToString('N')
try{
    foreach($phase in 'first','reopen'){
        & $java --enable-native-access=ALL-UNNAMED -Xmx768m -cp "$dir\test-classes;$app\*" com.nucleosome.ui.UiProbe $testDir $phase
        if($LASTEXITCODE){throw "UI $phase failed"}
    }
}finally{Remove-Item Env:NUC_TEST_PW}
