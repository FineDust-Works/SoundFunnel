param(
    [string]$PublishDir = "$PSScriptRoot\..\dist\windows",
    [string]$OutputDir = "$PSScriptRoot\..\dist\installer",
    [string]$Version = '0.7.4',
    [string]$Compiler = 'ISCC.exe'
)
$ErrorActionPreference = 'Stop'
$publish = (Resolve-Path -LiteralPath $PublishDir).Path
foreach ($file in @('SoundFunnel.exe', 'SoundFunnel.dll', 'coreclr.dll', 'updates\SoundFunnel-android.apk', 'updates\app-update.json')) {
    if (!(Test-Path -LiteralPath (Join-Path $publish $file))) { throw "Missing installer input: $file" }
}
$manifest = Get-Content -LiteralPath (Join-Path $publish 'updates\app-update.json') -Raw | ConvertFrom-Json
$apk = Get-Item -LiteralPath (Join-Path $publish 'updates\SoundFunnel-android.apk')
if ($manifest.versionName -ne $Version -or $manifest.size -ne $apk.Length -or
    $manifest.sha256 -ne (Get-FileHash -LiteralPath $apk.FullName -Algorithm SHA256).Hash.ToLowerInvariant()) {
    throw 'Android update metadata does not match the release APK/version.'
}
New-Item -ItemType Directory -Path $OutputDir -Force | Out-Null
$output = (Resolve-Path -LiteralPath $OutputDir).Path
& $Compiler "/DAppVersion=$Version" "/DPublishDir=$publish" "/DOutputDir=$output" "$PSScriptRoot\windows-installer.iss"
if ($LASTEXITCODE -ne 0) { throw "Installer compilation failed: $LASTEXITCODE" }
Get-Item -LiteralPath (Join-Path $output "SoundFunnel-Setup-$Version-windows-x64.exe")
