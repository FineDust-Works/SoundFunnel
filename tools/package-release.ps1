param(
    [Parameter(Mandatory)] [string]$Version,
    [string]$Compiler = "$env:LOCALAPPDATA\Programs\Inno Setup 6\ISCC.exe",
    [switch]$Publish
)
# Builds every release asset, including the update manifests the apps read from
# https://github.com/FineDust-Works/SoundFunnel/releases/latest/download/.
# Build the APK first: .\android\gradlew.bat -p android assembleDebug
$ErrorActionPreference = 'Stop'
$repo = [IO.Path]::GetFullPath((Join-Path $PSScriptRoot '..'))
if ($Version -notmatch '^\d+\.\d+\.\d+$') { throw 'Version must look like 1.2.3' }

$csproj = Get-Content -LiteralPath (Join-Path $repo 'windows\SoundFunnel\SoundFunnel.csproj') -Raw
if ($csproj -notmatch "<Version>$([regex]::Escape($Version))</Version>") { throw "windows/SoundFunnel/SoundFunnel.csproj <Version> is not $Version" }
$apk = Join-Path $repo 'android\app\build\outputs\apk\debug\app-debug.apk'
$metadata = Get-Content -LiteralPath (Join-Path (Split-Path -Parent $apk) 'output-metadata.json') -Raw | ConvertFrom-Json
if ($metadata.elements[0].versionName -ne $Version) { throw "Built APK is $($metadata.elements[0].versionName), not $Version. Rebuild it." }

$release = Join-Path $repo "dist\release-$Version"
if (Test-Path -LiteralPath $release) { Remove-Item -LiteralPath $release -Recurse -Force }
$publishDir = Join-Path $release 'windows'
$out = Join-Path $release 'out'
New-Item -ItemType Directory -Path $out -Force | Out-Null

dotnet publish (Join-Path $repo 'windows\SoundFunnel') -c Release -r win-x64 --self-contained true -o $publishDir -nologo -v q
if ($LASTEXITCODE -ne 0) { throw 'Sender build failed' }
Get-ChildItem -LiteralPath $publishDir -Filter *.pdb | Remove-Item
& (Join-Path $PSScriptRoot 'package-update.ps1') -Apk $apk -Destination (Join-Path $publishDir 'updates') | Out-Null
$setup = & (Join-Path $PSScriptRoot 'package-installer.ps1') -PublishDir $publishDir -OutputDir $out -Version $Version -Compiler $Compiler | Select-Object -Last 1
Compress-Archive -Path (Join-Path $publishDir '*') -DestinationPath (Join-Path $out 'SoundFunnel-windows-x64.zip')
Copy-Item -LiteralPath $apk -Destination (Join-Path $out 'SoundFunnel-android.apk')
Copy-Item -LiteralPath (Join-Path $publishDir 'updates\app-update.json') -Destination (Join-Path $out 'app-update.json')

$windows = [ordered]@{
    version = $Version
    file = $setup.Name
    size = $setup.Length
    sha256 = (Get-FileHash -LiteralPath $setup.FullName -Algorithm SHA256).Hash.ToLowerInvariant()
}
[IO.File]::WriteAllText((Join-Path $out 'windows-update.json'), ($windows | ConvertTo-Json), [Text.UTF8Encoding]::new($false))

$sums = Get-ChildItem -LiteralPath $out -File | Where-Object Name -ne 'SHA256SUMS.txt' | Sort-Object Name | ForEach-Object {
    '{0}  {1}' -f (Get-FileHash -LiteralPath $_.FullName -Algorithm SHA256).Hash.ToLowerInvariant(), $_.Name
}
[IO.File]::WriteAllLines((Join-Path $out 'SHA256SUMS.txt'), $sums, [Text.UTF8Encoding]::new($false))
Get-ChildItem -LiteralPath $out -File | Select-Object Name, Length | Format-Table -AutoSize | Out-String | Write-Output

if ($Publish) {
    $assets = Get-ChildItem -LiteralPath $out -File | ForEach-Object FullName
    gh release create "v$Version" --target main --title "SoundFunnel v$Version" --generate-notes @assets
    if ($LASTEXITCODE -ne 0) { throw 'gh release create failed' }
}
