$ErrorActionPreference = 'Stop'
$repo = [IO.Path]::GetFullPath((Join-Path $PSScriptRoot '..'))
$dist = Join-Path $repo 'dist'
$target = Join-Path $dist 'windows'
$exe = Join-Path $target 'SoundFunnel.exe'
$stage = Join-Path $repo '.tools\sender-publish'
$backup = Join-Path $repo ('.tools\sender-rollback-' + (Get-Date -Format 'yyyyMMdd-HHmmss-fff'))

# Build first. Never run an executable from the staging or versioned directories.
dotnet publish (Join-Path $repo 'windows\SoundFunnel') -c Release -r win-x64 --self-contained true -o $stage
if ($LASTEXITCODE -ne 0) { throw 'Sender build failed; installed sender was not changed.' }
if (!(Test-Path -LiteralPath (Join-Path $stage 'SoundFunnel.exe'))) { throw 'Missing published sender' }

$oldBuilds = @(Get-ChildItem -LiteralPath $dist -Directory | Where-Object { $_.Name -like 'windows-*' })
$allowedPaths = @($exe) + @($oldBuilds | ForEach-Object { Join-Path $_.FullName 'SoundFunnel.exe' })
$running = @(Get-Process SoundFunnel -ErrorAction SilentlyContinue | Where-Object { $_.Path -in $allowedPaths })
# New versions exit gracefully and restore PC mute before files are replaced.
if ($running.Count) {
    try {
        $sid = [Security.Principal.WindowsIdentity]::GetCurrent().User.Value
        $signal = [Threading.EventWaitHandle]::OpenExisting("Local\SoundFunnel-$sid-exit")
        try { [void]$signal.Set() } finally { $signal.Dispose() }
    } catch [Threading.WaitHandleCannotBeOpenedException] { }
    foreach ($process in $running) {
        if (!$process.WaitForExit(5000)) { $process | Stop-Process; $process.WaitForExit() }
    }
}

New-Item -ItemType Directory -Path $target -Force | Out-Null
New-Item -ItemType Directory -Path $backup -Force | Out-Null
Get-ChildItem -LiteralPath $target -File | Copy-Item -Destination $backup
try {
    # Keep the updates subdirectory and user settings; publish replaces only runtime files.
    Get-ChildItem -LiteralPath $stage -File | Copy-Item -Destination $target -Force
    $registration = 'HKCU:\Software\SoundFunnel'
    New-Item -Path $registration -Force | Out-Null
    New-ItemProperty -Path $registration -Name ExecutablePath -Value $exe -PropertyType String -Force | Out-Null
    $settingsPath = Join-Path $env:LOCALAPPDATA 'SoundFunnel\settings.json'
    $autoStart = $true
    if (Test-Path -LiteralPath $settingsPath) { $autoStart = (Get-Content -LiteralPath $settingsPath -Raw | ConvertFrom-Json).AutoStart }
    $run = 'HKCU:\Software\Microsoft\Windows\CurrentVersion\Run'
    if ($autoStart) { New-ItemProperty -Path $run -Name SoundFunnel -Value ('"' + $exe + '" --background') -PropertyType String -Force | Out-Null }
    else { Remove-ItemProperty -Path $run -Name SoundFunnel -ErrorAction SilentlyContinue }
} catch {
    Get-ChildItem -LiteralPath $backup -File | Copy-Item -Destination $target -Force
    throw
} finally {
    if (Test-Path -LiteralPath $exe) { Start-Process -FilePath $exe -ArgumentList '--background' -WindowStyle Hidden }
}

# Retire old entry points without deleting builds. A shortcut opens the fixed executable.
$shell = New-Object -ComObject WScript.Shell
foreach ($folder in $oldBuilds) {
    $oldExe = Join-Path $folder.FullName 'SoundFunnel.exe'
    if (Test-Path -LiteralPath $oldExe) {
        $retired = $oldExe + '.disabled-' + (Get-Date -Format 'yyyyMMdd-HHmmss-fff')
        Move-Item -LiteralPath $oldExe -Destination $retired
    }
    $shortcut = $shell.CreateShortcut((Join-Path $folder.FullName 'SoundFunnel.lnk'))
    $shortcut.TargetPath = $exe; $shortcut.WorkingDirectory = $target; $shortcut.IconLocation = $exe
    $shortcut.Save()
}
$shortcut = $shell.CreateShortcut((Join-Path $repo 'SoundFunnel.lnk'))
$shortcut.TargetPath = $exe; $shortcut.WorkingDirectory = $target; $shortcut.IconLocation = $exe
$shortcut.Save()
Write-Output "Deployed sender to fixed path: $exe"
Write-Output "Previous runtime backup: $backup"
