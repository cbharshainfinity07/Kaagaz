param()

$ErrorActionPreference = 'Stop'
$root = Split-Path -Parent $PSScriptRoot
Push-Location -LiteralPath $root
try {
    $tooling = Join-Path $root '.tooling'
    if (Test-Path -LiteralPath "$tooling/java") {
        $localJdk = Get-ChildItem -LiteralPath "$tooling/java" -Directory | Select-Object -First 1
        if (-not $env:JAVA_HOME -and $localJdk) { $env:JAVA_HOME = $localJdk.FullName }
    }
    if (-not $env:ANDROID_HOME) {
        $sdkCandidates = @($env:ANDROID_SDK_ROOT, "$tooling/sdk", "$env:LOCALAPPDATA/Android/Sdk")
        $env:ANDROID_HOME = $sdkCandidates | Where-Object { $_ -and (Test-Path -LiteralPath $_) } |
            Select-Object -First 1
    }
    if (-not $env:GRADLE_USER_HOME -and (Test-Path -LiteralPath "$tooling/gradle-home")) {
        $env:GRADLE_USER_HOME = "$tooling/gradle-home"
    }
    if (-not $env:ANDROID_HOME) { throw 'Set ANDROID_HOME to the Android SDK location.' }

    & '.\gradlew.bat' :app:testDebugUnitTest :app:lintDebug :app:assembleDebug --console=plain
    if ($LASTEXITCODE -ne 0) { throw 'Kaagaz failed the build, lint, or unit-test gate.' }

    $apk = Join-Path $root 'app/build/outputs/apk/debug/app-debug.apk'
    $buildTools = Join-Path $env:ANDROID_HOME 'build-tools/36.0.0'
    $permissions = & "$buildTools/aapt2.exe" dump permissions $apk
    if ($LASTEXITCODE -ne 0) { throw 'Could not read APK permissions.' }
    if ($permissions -match "name='android.permission.INTERNET'") { throw 'APK unexpectedly declares INTERNET.' }
    if (-not ($permissions -match "name='android.permission.CAMERA'")) { throw 'APK has no camera permission.' }
    foreach ($permission in 'READ_CALENDAR', 'WRITE_CALENDAR', 'SEND_SMS', 'READ_CONTACTS') {
        if ($permissions -match "name='android.permission.$permission'") {
            throw "Confirmation-based handoffs should run without the $permission permission."
        }
    }
    & "$buildTools/apksigner.bat" verify $apk
    if ($LASTEXITCODE -ne 0) { throw 'APK signature verification failed.' }
    & "$buildTools/zipalign.exe" -c -P 16 4 $apk
    if ($LASTEXITCODE -ne 0) { throw 'APK alignment verification failed.' }

    Add-Type -AssemblyName System.IO.Compression.FileSystem
    $archive = [IO.Compression.ZipFile]::OpenRead($apk)
    try {
        $entries = $archive.Entries.FullName
        if ($entries -match '\.(task|litertlm|gguf)$') { throw 'An external LLM model was packaged inside the APK.' }
        if ($entries -notcontains 'lib/arm64-v8a/libllm_inference_engine_jni.so') {
            throw 'The Android ARM64 inference library is missing.'
        }
        foreach ($scriptName in 'gocrlatin', 'gocrdevanagari') {
            if (-not ($entries -match "assets/mlkit-google-ocr-models/.*$scriptName")) {
                throw "Bundled OCR assets missing for $scriptName."
            }
        }
    } finally {
        $archive.Dispose()
    }

    [array]$tests = Get-ChildItem 'app/build/test-results/testDebugUnitTest' -Filter 'TEST-*.xml'
    if ($tests.Count -eq 0) { throw 'No Android host test results were found.' }
    $count = 0
    $skipped = 0
    foreach ($result in $tests) {
        [xml]$report = Get-Content -LiteralPath $result.FullName -Raw -Encoding UTF8
        $count += [int]$report.testsuite.tests
        $skipped += [int]$report.testsuite.skipped
        if ([int]$report.testsuite.failures -ne 0 -or [int]$report.testsuite.errors -ne 0) {
            throw "Test failures in $($result.Name)."
        }
    }
    if ($count -eq 0) { throw 'The host test suite reported zero tests.' }

    $fixturePath = 'app/src/test/resources/document-corpus.json'
    $fixtures = Get-Content -LiteralPath $fixturePath -Raw -Encoding UTF8 | ConvertFrom-Json
    $sampleDir = 'app/src/test/resources/document-samples'
    $sampleExpectations = Get-Content -LiteralPath (Join-Path $sampleDir 'expected.json') -Raw -Encoding UTF8 |
        ConvertFrom-Json
    $samples = foreach ($sample in $sampleExpectations) {
        $textPath = Join-Path $sampleDir "$($sample.id).txt"
        $sample | Add-Member -NotePropertyName text -NotePropertyValue (
            Get-Content -LiteralPath $textPath -Raw -Encoding UTF8
        ) -PassThru
    }
    $sections = foreach ($fixture in @($samples) + @($fixtures)) {
        $id = [Net.WebUtility]::HtmlEncode($fixture.id)
        $page = [Net.WebUtility]::HtmlEncode($fixture.text)
        $expected = [Net.WebUtility]::HtmlEncode(($fixture | Select-Object -ExcludeProperty text, id | ConvertTo-Json -Compress))
        "<section><header><h2>$id</h2><p>$expected</p></header><pre>$page</pre></section>"
    }
    $html = @"
<!doctype html>
<html lang="en">
<head>
<meta charset="utf-8">
<title>Kaagaz camera test pages</title>
<style>
body{margin:2rem auto;max-width:55rem;padding:0 1rem;background:#f5f5f0;color:#18251e;font:18px system-ui}
section{margin:2rem 0;break-after:page}
h2{font-size:1.15rem}
section p{overflow-wrap:anywhere}
pre{min-height:15rem;padding:2rem;border:1px solid #aaa;background:#fff;color:#111;white-space:pre-wrap;font:22px/1.65 system-ui}
@media print{body{margin:0;max-width:none;background:white}body>header,section>header{display:none}section{margin:0}pre{border:0}}
</style>
</head>
<body>
<header><h1>Kaagaz camera test pages</h1><p>The six synthetic demo documents appear first. Point the phone at the white page only. Expected results appear above it and are hidden in print. Use the payment draft only to inspect details and then back out.</p></header>
$($sections -join [Environment]::NewLine)
</body></html>
"@
    $cameraPages = Join-Path $root 'app/build/reports/kaagaz-camera-pages.html'
    Set-Content -LiteralPath $cameraPages -Value $html -Encoding UTF8

    Write-Output "Passed $count host tests ($skipped skipped), lint, APK signature, alignment, and offline packaging checks."
    Write-Output "Test report: $root/app/build/reports/tests/testDebugUnitTest/index.html"
    Write-Output "Printable camera pages: $cameraPages"
    Write-Output 'Run the physical-device checks in TESTING.md before the demo.'
} finally {
    Pop-Location
}
