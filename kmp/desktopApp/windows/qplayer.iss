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

[Code]
const
  QPlayerUninstallKey = 'SOFTWARE\Microsoft\Windows\CurrentVersion\Uninstall\{8F3A1C2E-5B6D-4E7F-9A0B-1C2D3E4F5A6B}_is1';
  QPlayerEventPrefix = 'Local\QPlayer.Update.';
  ProcessQueryAndWait = $00101000;
  Synchronize = $00100000;
  EventModifyState = $0002;
  WaitObject = 0;
  WaitTimeout = 258;

var
  SilentSource: THandle;
  SilentDirs: array of THandle;
  RestartQPlayer: String;

function OpenProcess(Access: DWORD; Inherit: BOOL; ProcessId: DWORD): THandle;
  external 'OpenProcess@kernel32.dll stdcall setuponly';
function QueryFullProcessImageName(Process: THandle; Flags: DWORD; Name: String; var Size: DWORD): BOOL;
  external 'QueryFullProcessImageNameW@kernel32.dll stdcall setuponly';
function OpenEvent(Access: DWORD; Inherit: BOOL; Name: String): THandle;
  external 'OpenEventW@kernel32.dll stdcall setuponly';
function SetEvent(Event: THandle): BOOL;
  external 'SetEvent@kernel32.dll stdcall setuponly';
function CloseHandle(Handle: THandle): BOOL;
  external 'CloseHandle@kernel32.dll stdcall setuponly';
function WaitForSingleObject(Handle: THandle; Milliseconds: DWORD): DWORD;
  external 'WaitForSingleObject@kernel32.dll stdcall setuponly';
function OpenReadOnlyPath(Name: String; Access, Share: DWORD; Security: THandle;
  Creation, Flags: DWORD; Template: THandle): THandle;
  external 'CreateFileW@kernel32.dll stdcall setuponly';

function LockSetupSource: Boolean;
var
  Source, Dir, Parent: String;
  Handle: THandle;
  Count: Integer;
begin
  Result := False;
  Source := ExpandConstant('{srcexe}');
  Dir := ExtractFileDir(Source);
  while Dir <> '' do begin
    Parent := ExtractFileDir(Dir);
    if Parent = Dir then Break;
    { Read attributes only; deny write and delete sharing through this directory. }
    Handle := OpenReadOnlyPath(Dir, $80, 1, 0, 3, $02200000, 0);
    if Handle = THandle(-1) then Exit;
    Count := GetArrayLength(SilentDirs);
    SetArrayLength(SilentDirs, Count + 1);
    SilentDirs[Count] := Handle;
    Dir := Parent;
  end;
  SilentSource := OpenReadOnlyPath(Source, $80000000, 1, 0, 3, $00200000, 0);
  if SilentSource = THandle(-1) then
    SilentSource := 0;
  Result := SilentSource <> 0;
end;

function PrepareToInstall(var NeedsRestart: Boolean): String;
var
  PidText, Ticket, RegisteredDir, ExpectedApp, Image: String;
  Pid, I: Integer;
  ImageLength: DWORD;
  AppProcess, Ready, Accepted: THandle;
begin
  Result := '';
  PidText := ExpandConstant('{param:QPLAYERUPDATEPID|}');
  Ticket := ExpandConstant('{param:QPLAYERUPDATETICKET|}');
  if (PidText = '') and (Ticket = '') then
    Exit;  { All normal installs keep their existing behavior. }

  Result := 'QPlayer silent update could not validate the existing installation.';
  Pid := StrToIntDef(PidText, 0);
  if not WizardSilent or (Pid <= 0) or (Length(Ticket) <> 32) then Exit;
  for I := 1 to Length(Ticket) do
    if Pos(Ticket[I], '0123456789abcdef') = 0 then Exit;
  if not IsAdminInstallMode or not Is64BitInstallMode then Exit;
  if not RegQueryStringValue(HKLM64, QPlayerUninstallKey, 'InstallLocation', RegisteredDir) then Exit;
  if RegisteredDir = '' then Exit;
  if CompareText(RemoveBackslashUnlessRoot(RegisteredDir),
    RemoveBackslashUnlessRoot(WizardDirValue)) <> 0 then Exit;
  ExpectedApp := AddBackslash(RegisteredDir) + 'qplayer.exe';

  AppProcess := OpenProcess(ProcessQueryAndWait, False, Pid);
  if AppProcess = 0 then Exit;
  try
    SetLength(Image, 32768);
    ImageLength := Length(Image);
    if not QueryFullProcessImageName(AppProcess, 0, Image, ImageLength) then Exit;
    SetLength(Image, ImageLength);
    if CompareText(Image, ExpectedApp) <> 0 then Exit;
    if WaitForSingleObject(AppProcess, 0) <> WaitTimeout then Exit;

    Ready := OpenEvent(EventModifyState, False, QPlayerEventPrefix + Ticket);
    if Ready = 0 then Exit;
    try
      Accepted := OpenEvent(Synchronize, False, QPlayerEventPrefix + Ticket + '.Accepted');
      if Accepted = 0 then Exit;
      try
        { Retain the verified source and its directories before the app releases its handles. }
        if not LockSetupSource then Exit;
        if not SetEvent(Ready) then Exit;
        if WaitForSingleObject(Accepted, 5000) <> WaitObject then Exit;
      finally
        CloseHandle(Accepted);
      end;
      if WaitForSingleObject(AppProcess, 60000) <> WaitObject then begin
        Result := 'QPlayer did not exit in time. Run Setup manually to update it.';
        Exit;
      end;
      { Install-on-exit: the user quit QPlayer, so don't reopen it afterwards. }
      if ExpandConstant('{param:QPLAYERNORESTART|}') <> '1' then
        RestartQPlayer := ExpectedApp;
      Result := '';
    finally
      CloseHandle(Ready);
    end;
  finally
    CloseHandle(AppProcess);
  end;
end;

procedure DeinitializeSetup;
var
  RestartResult, I: Integer;
begin
  if SilentSource <> 0 then CloseHandle(SilentSource);
  for I := 0 to GetArrayLength(SilentDirs) - 1 do CloseHandle(SilentDirs[I]);
  { After handoff, return to the original user's app even if installation was interrupted. }
  if RestartQPlayer <> '' then
    if not ExecAsOriginalUser(RestartQPlayer, '', ExtractFileDir(RestartQPlayer), SW_SHOWNORMAL,
      ewNoWait, RestartResult) then
      Log('QPlayer could not be restarted: ' + IntToStr(RestartResult));
end;
