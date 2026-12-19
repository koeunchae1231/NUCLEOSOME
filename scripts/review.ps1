param([ValidateSet('build','test','ui','smoke')][string]$Mode='test')
$ErrorActionPreference='Stop'
$root=Split-Path -Parent $PSScriptRoot
Set-Location $root
$repo="$root\target\verification\m2"
$dir="$root\target\review-build"
$names='sqlite-jdbc-3.45.3.0','slf4j-api-1.7.36','bcprov-jdk18on-1.83','pdfbox-3.0.6','pdfbox-io-3.0.6','fontbox-3.0.6','commons-logging-1.3.5'
function Resolve-Library([string]$name) {
    $files=@(Get-ChildItem $repo -Recurse -File -Filter "$name.jar")
    if ($files.Count -ne 1) { throw "Expected one $name.jar" }
    $files[0].FullName
}
$libs=($names | ForEach-Object { Resolve-Library $_ }) -join ';'
$fx=('base','graphics','controls' | ForEach-Object { Resolve-Library "javafx-$_-24.0.2-win" }) -join ';'
$modules=@('--module-path',$fx,'--add-modules','javafx.controls')
$cp="$dir\classes;$dir\review;$libs"
if ($Mode -in 'build','test') {
    & target/verification/apache-maven-3.9.11/bin/mvn.cmd -o "-Dmaven.repo.local=$repo" -f scripts/review-pom.xml -Preview clean package
    if($LASTEXITCODE){throw 'Maven failed'}
    $sources=(Get-ChildItem src/review/java -Recurse -Filter *.java).FullName
    & javac -encoding UTF-8 @modules -cp $cp -d "$dir\review" $sources
    if($LASTEXITCODE){throw 'Review compilation failed'}
    & "C:\Program Files\Java\jdk-24\bin\jar.exe" --create --file "$dir\review.jar" --main-class com.nucleosome.review.ReviewApp -C "$dir\review" .
    if($LASTEXITCODE){throw 'Review packaging failed'}
    if($Mode -eq 'build'){return}
}
$main='com.nucleosome.review.ReviewApp'
$options=@()
if($Mode -eq 'smoke'){$options=@('--smoke')}
if($Mode -eq 'test'){$main='com.nucleosome.review.Checks'}
& java @modules --enable-native-access=javafx.graphics,ALL-UNNAMED "-Dpdfbox.fontcache=$dir" -cp "$dir\classes;$dir\review.jar;$libs" $main @options
if($LASTEXITCODE){throw 'Review failed'}


