param([Parameter(Mandatory=$true)][string]$SampleDirectory)
$ErrorActionPreference = 'Stop'
Add-Type -AssemblyName System.Runtime.WindowsRuntime
Add-Type -AssemblyName System.Drawing
$null = [Windows.Storage.StorageFile, Windows.Storage, ContentType=WindowsRuntime]
$null = [Windows.Data.Pdf.PdfDocument, Windows.Data.Pdf, ContentType=WindowsRuntime]
$null = [Windows.Storage.Streams.InMemoryRandomAccessStream, Windows.Storage.Streams, ContentType=WindowsRuntime]
$null = [Windows.Graphics.Imaging.BitmapDecoder, Windows.Graphics.Imaging, ContentType=WindowsRuntime]
$null = [Windows.Graphics.Imaging.SoftwareBitmap, Windows.Graphics.Imaging, ContentType=WindowsRuntime]
$null = [Windows.Media.Ocr.OcrEngine, Windows.Foundation, ContentType=WindowsRuntime]
$null = [Windows.Media.Ocr.OcrResult, Windows.Foundation, ContentType=WindowsRuntime]

$methods = [System.WindowsRuntimeSystemExtensions].GetMethods() | Where-Object {
    $_.Name -eq 'AsTask' -and $_.GetParameters().Count -eq 1
}
$generic = $methods | Where-Object { $_.GetParameters()[0].ParameterType.Name -eq 'IAsyncOperation`1' }
$action = $methods | Where-Object { $_.GetParameters()[0].ParameterType.Name -eq 'IAsyncAction' }
function Await-Result($operation, [Type]$type) {
    $task = $generic.MakeGenericMethod($type).Invoke($null, @($operation))
    $task.GetAwaiter().GetResult()
}

$engine = [Windows.Media.Ocr.OcrEngine]::TryCreateFromUserProfileLanguages()
if ($null -eq $engine) { throw 'No OCR language in profile' }
"OCR language: $($engine.RecognizerLanguage.LanguageTag)"
$encoded = @{}
foreach ($stem in 'before','after') {
    $source = Await-Result ([Windows.Storage.StorageFile]::GetFileFromPathAsync(
        (Resolve-Path (Join-Path $SampleDirectory "$stem.pdf")).Path)) ([Windows.Storage.StorageFile])
    $pdf = Await-Result ([Windows.Data.Pdf.PdfDocument]::LoadFromFileAsync($source)) ([Windows.Data.Pdf.PdfDocument])
    if ($pdf.PageCount -ne 1) { throw 'Unexpected page count' }
    $page = $pdf.GetPage(0)
    $stream = [Windows.Storage.Streams.InMemoryRandomAccessStream]::new()
    try {
        $render = $page.RenderToStreamAsync($stream)
        $action.Invoke($null, @($render)).GetAwaiter().GetResult()
        $stream.Seek(0)
        $decoder = Await-Result ([Windows.Graphics.Imaging.BitmapDecoder]::CreateAsync($stream)) ([Windows.Graphics.Imaging.BitmapDecoder])
        $bitmap = Await-Result ($decoder.GetSoftwareBitmapAsync()) ([Windows.Graphics.Imaging.SoftwareBitmap])
        try {
            $result = Await-Result ($engine.RecognizeAsync($bitmap)) ([Windows.Media.Ocr.OcrResult])
            "$stem OCR: $($result.Text)"
            if ($result.Text -notmatch 'PUBLIC DOCUMENT') { throw 'Public text was not recognized' }
            if ($stem -eq 'before' -and $result.Text -notmatch 'SYNTHETIC SECRET') { throw 'Missing positive control' }
            if ($stem -eq 'after' -and ($result.Text -match 'SYNTHETIC SECRET' -or $result.Text -notmatch 'REDACTED')) {
                throw 'Unexpected redacted text'
            }
        } finally { $bitmap.Dispose() }
        $stream.Seek(0)
        $netStream = [System.IO.WindowsRuntimeStreamExtensions]::AsStreamForRead($stream)
        try {
            $image = [System.Drawing.Bitmap]::new($netStream)
            try {
                $path = Join-Path (Resolve-Path $SampleDirectory).Path "$stem.png"
                $image.Save($path, [System.Drawing.Imaging.ImageFormat]::Png)
                $encoded[$stem] = [System.Drawing.Bitmap]::new($path)
            } finally { $image.Dispose() }
        } finally { $netStream.Dispose() }
    } finally { $page.Dispose(); $stream.Dispose() }
}
try {
    $first = $encoded.before
    $second = $encoded.after
    if ($first.Size -ne $second.Size) { throw 'Page dimensions changed' }
    for ($y = 0; $y -lt [int]($first.Height * 0.36); $y++) {
        for ($x = 0; $x -lt $first.Width; $x++) {
            if ($first.GetPixel($x,$y).ToArgb() -ne $second.GetPixel($x,$y).ToArgb()) {
                throw "Public area changed at $x,$y"
            }
        }
    }
    'Rendered public region and page dimensions preserved OK'
} finally { foreach ($image in $encoded.Values) { $image.Dispose() } }
