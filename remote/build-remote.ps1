# Builds realDeX Remote.exe with the C# compiler that comes with Windows (.NET Framework 4), no SDK needed.
#   powershell -ExecutionPolicy Bypass -File build-remote.ps1
$ErrorActionPreference = 'Stop'
$here = $PSScriptRoot
$csc = "$env:WINDIR\Microsoft.NET\Framework64\v4.0.30319\csc.exe"
& $csc /nologo /target:winexe /optimize+ /out:"$here\realDeX Remote.exe" `
    /r:System.Windows.Forms.dll /r:System.Drawing.dll "$here\RealDexRemote.cs"
if ($LASTEXITCODE) { throw "csc failed" }
Write-Host "done: $here\realDeX Remote.exe"
