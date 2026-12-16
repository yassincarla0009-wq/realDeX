# Builds realDeX.apk with the Android SDK tools directly (no Gradle):
#   aapt2 (manifest) -> javac -> d8 (dex) -> zipalign -> apksigner
#   powershell -ExecutionPolicy Bypass -File build.ps1
$ErrorActionPreference = 'Stop'
$here = $PSScriptRoot
$sdk  = 'E:\Android\Sdk'
$bt   = "$sdk\build-tools\37.0.0"
$jar  = "$sdk\platforms\android-36\android.jar"
$out  = "$here\out"

Remove-Item -Recurse -Force $out -ErrorAction SilentlyContinue
New-Item -ItemType Directory -Force "$out\classes", "$out\dex" | Out-Null

Write-Host "1/5 manifest"
& "$bt\aapt2.exe" compile --dir "$here\res" -o "$out\res.zip"
if ($LASTEXITCODE) { throw "aapt2 compile failed" }
& "$bt\aapt2.exe" link -o "$out\base.apk" --manifest "$here\AndroidManifest.xml" -I $jar "$out\res.zip"
if ($LASTEXITCODE) { throw "aapt2 failed" }

Write-Host "2/5 java"
$src = Get-ChildItem "$here\src" -Recurse -Filter *.java | ForEach-Object FullName
# Java's own classes from the JDK (Java 8 API level), Android's from android.jar; d8 desugars lambdas.
& javac -nowarn -Xlint:-options --release 8 -classpath $jar -encoding UTF-8 -d "$out\classes" @src
if ($LASTEXITCODE) { throw "javac failed" }
& jar cf "$out\classes.jar" -C "$out\classes" .

Write-Host "3/5 dex"
& "$bt\d8.bat" --release --min-api 31 --lib $jar --output "$out\dex" "$out\classes.jar"
if ($LASTEXITCODE) { throw "d8 failed" }

Write-Host "4/5 package"
Copy-Item "$out\base.apk" "$out\unsigned.apk"
Add-Type -AssemblyName System.IO.Compression.FileSystem
$z = [System.IO.Compression.ZipFile]::Open("$out\unsigned.apk", 'Update')
[System.IO.Compression.ZipFileExtensions]::CreateEntryFromFile($z, "$out\dex\classes.dex", 'classes.dex') | Out-Null
$z.Dispose()
& "$bt\zipalign.exe" -f 4 "$out\unsigned.apk" "$out\aligned.apk"
if ($LASTEXITCODE) { throw "zipalign failed" }

Write-Host "5/5 sign"
$ks = "$here\debug.keystore"
if (-not (Test-Path $ks)) {
    & keytool -genkeypair -keystore $ks -storepass android -keypass android -alias realdex `
        -keyalg RSA -keysize 2048 -validity 10000 -dname "CN=realDeX" | Out-Null
}
& "$bt\apksigner.bat" sign --ks $ks --ks-pass pass:android --key-pass pass:android --out "$here\realDeX.apk" "$out\aligned.apk"
if ($LASTEXITCODE) { throw "apksigner failed" }
Write-Host "done: $here\realDeX.apk"
