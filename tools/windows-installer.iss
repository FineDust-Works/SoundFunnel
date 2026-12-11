#ifndef AppVersion
  #define AppVersion "0.7.5"
#endif
#ifndef PublishDir
  #error PublishDir must point to a self-contained win-x64 publish folder
#endif
#ifndef OutputDir
  #define OutputDir "..\dist\installer"
#endif

[Setup]
AppId={{4CB926E9-AAD3-461B-929C-F71E968C3DF9}
AppName=SoundFunnel
AppVersion={#AppVersion}
AppPublisher=FineDust Works
AppPublisherURL=https://github.com/FineDust-Works/SoundFunnel
DefaultDirName={localappdata}\Programs\SoundFunnel
DefaultGroupName=SoundFunnel
PrivilegesRequired=lowest
ArchitecturesAllowed=x64compatible
ArchitecturesInstallIn64BitMode=x64compatible
MinVersion=10.0.22000
OutputDir={#OutputDir}
OutputBaseFilename=SoundFunnel-Setup-{#AppVersion}-windows-x64
SetupIconFile=..\windows\SoundFunnel\SoundFunnel.ico
UninstallDisplayIcon={app}\SoundFunnel.exe
Compression=lzma2
SolidCompression=yes
WizardStyle=modern
CloseApplications=yes
RestartApplications=no
SetupLogging=yes

[Languages]
Name: "korean"; MessagesFile: "compiler:Languages\Korean.isl"
Name: "english"; MessagesFile: "compiler:Default.isl"

[Tasks]
Name: "desktopicon"; Description: "{cm:CreateDesktopIcon}"; GroupDescription: "{cm:AdditionalIcons}"; Flags: unchecked

[Files]
Source: "{#PublishDir}\*"; DestDir: "{app}"; Excludes: "*.pdb"; Flags: ignoreversion recursesubdirs createallsubdirs

[Icons]
Name: "{group}\SoundFunnel"; Filename: "{app}\SoundFunnel.exe"; WorkingDir: "{app}"
Name: "{autodesktop}\SoundFunnel"; Filename: "{app}\SoundFunnel.exe"; WorkingDir: "{app}"; Tasks: desktopicon

[Run]
Filename: "{app}\SoundFunnel.exe"; Description: "{cm:LaunchProgram,SoundFunnel}"; Flags: nowait postinstall skipifsilent unchecked
; The sender's in-app updater runs setup with /SILENT /RESTARTSENDER=1 after exiting itself.
Filename: "{app}\SoundFunnel.exe"; Flags: nowait; Check: RestartSender

[Code]
function RestartSender: Boolean;
begin
  Result := WizardSilent and (ExpandConstant('{param:RESTARTSENDER|0}') = '1');
end;

// The sender owns its startup preference. Remove only this installation's entry,
// leaving another portable installation and the user's settings untouched.
procedure CurUninstallStepChanged(CurUninstallStep: TUninstallStep);
var
  Command: String;
begin
  if CurUninstallStep = usPostUninstall then
    if RegQueryStringValue(HKCU, 'Software\Microsoft\Windows\CurrentVersion\Run', 'SoundFunnel', Command) then
      if CompareText(Command, '"' + ExpandConstant('{app}\SoundFunnel.exe') + '" --background') = 0 then
        RegDeleteValue(HKCU, 'Software\Microsoft\Windows\CurrentVersion\Run', 'SoundFunnel');
end;
