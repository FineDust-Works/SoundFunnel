param(
    [string]$Apk = "$PSScriptRoot\..\android\app\build\outputs\apk\debug\app-debug.apk",
    [string]$Destination = "$PSScriptRoot\..\dist\windows\updates"
)
$ErrorActionPreference = 'Stop'
$metadataPath = Join-Path (Split-Path -Parent $Apk) 'output-metadata.json'
$metadata = Get-Content -LiteralPath $metadataPath -Raw | ConvertFrom-Json
if ($metadata.applicationId -ne 'com.soundfunnel.app' -or $metadata.elements.Count -ne 1) { throw 'Expected a single SoundFunnel APK' }
$release = $metadata.elements[0]
if ($release.outputFile -ne (Split-Path -Leaf $Apk)) { throw 'APK does not match build metadata' }
New-Item -ItemType Directory -Force -Path $Destination | Out-Null
$target = Join-Path $Destination 'SoundFunnel-android.apk'
Copy-Item -LiteralPath $Apk -Destination $target -Force
$manifest = [ordered]@{
    versionCode = $release.versionCode
    versionName = $release.versionName
    size = (Get-Item -LiteralPath $target).Length
    sha256 = (Get-FileHash -LiteralPath $target -Algorithm SHA256).Hash.ToLowerInvariant()
}
[IO.File]::WriteAllText((Join-Path $Destination 'app-update.json'), ($manifest | ConvertTo-Json), [Text.UTF8Encoding]::new($false))
Write-Output "Packaged Android $($release.versionName) in $Destination"
