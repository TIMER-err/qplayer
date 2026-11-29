#ifndef AppVersion
  #error Pass /DAppVersion=<version> to ISCC.
#endif
#define NumericAppVersion Copy(AppVersion, 1, Pos("-", AppVersion + "-") - 1)
#define SourceFolder "..\build\compose\binaries\main\graalvm-app\QPlayer"
#define AppIcon "..\src\main\resources\tray\qplayer.ico"

[Setup]
; Keep the installed v2.x identity, scope, and existing destination (including custom paths).
AppId={{8F3A1C2E-5B6D-4E7F-9A0B-1C2D3E4F5A6B}
AppName=QPlayer
AppVersion={#AppVersion}
AppPublisher=t1m3
VersionInfoVersion={#NumericAppVersion}
VersionInfoTextVersion={#AppVersion}
PrivilegesRequired=admin
ArchitecturesAllowed=x64compatible
ArchitecturesInstallIn64BitMode=x64compatible
DefaultDirName={autopf}\QPlayer
UsePreviousAppDir=yes
DefaultGroupName=QPlayer
DisableProgramGroupPage=yes
SetupIconFile={#AppIcon}
UninstallDisplayIcon={app}\qplayer.ico
OutputBaseFilename=QPlayer-windows-x64-setup
Compression=lzma2/max
SolidCompression=yes
WizardStyle=modern

[Files]
Source: "{#SourceFolder}\*"; DestDir: "{app}"; Flags: recursesubdirs ignoreversion
Source: "{#AppIcon}"; DestDir: "{app}"; DestName: "qplayer.ico"; Flags: ignoreversion

[Tasks]
Name: "desktopicon"; Description: "{cm:CreateDesktopIcon}"; GroupDescription: "{cm:AdditionalIcons}"; Flags: unchecked

[Icons]
Name: "{group}\QPlayer"; Filename: "{app}\qplayer.exe"; IconFilename: "{app}\qplayer.ico"; AppUserModelID: "dev.t1m3.qplayer"
Name: "{autodesktop}\QPlayer"; Filename: "{app}\qplayer.exe"; IconFilename: "{app}\qplayer.ico"; Tasks: desktopicon; AppUserModelID: "dev.t1m3.qplayer"

[Run]
Filename: "{app}\qplayer.exe"; Description: "{cm:LaunchProgram,QPlayer}"; Flags: nowait postinstall skipifsilent
