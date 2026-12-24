; Inno Setup script for WeTube Music by WFS Project.
; Build: cargo build --release, then
;   iscc installer\wetube-music.iss
; Output: installer\Output\WeTubeMusic-setup-<version>.exe
; ARM64: cargo build --release --target aarch64-pc-windows-msvc, then
;   iscc /DArm64 installer\wetube-music.iss  ->  WeTubeMusic-setup-<version>-arm64.exe

#define AppName "WeTube Music"
; A nightly build passes its own: iscc /DAppVersion=0.2.34-nightly.20261110
#ifndef AppVersion
  #define AppVersion "0.5.0"
#endif
#define AppExe "wetube-music.exe"
#ifdef Arm64
  #define Arch "arm64"
  #define Suffix "-arm64"
  #define BinDir "..\target\aarch64-pc-windows-msvc\release"
#else
  #define Arch "x64compatible"
  #define Suffix ""
  #define BinDir "..\target\release"
#endif

[Setup]
AppId={{D527FFEB-3E21-4D66-A970-6DDF9965973E}
AppName={#AppName}
AppVersion={#AppVersion}
AppPublisher=WFS Project
AppPublisherURL=https://github.com/wawan-wfs/WeTube-Music
AppSupportURL=https://github.com/wawan-wfs/WeTube-Music/issues
DefaultDirName={autopf}\{#AppName}
DefaultGroupName={#AppName}
DisableProgramGroupPage=yes
UsePreviousGroup=no
; Per-user install by default (no UAC prompt); the user can pick all-users instead.
PrivilegesRequired=lowest
PrivilegesRequiredOverridesAllowed=dialog
ArchitecturesAllowed={#Arch}
ArchitecturesInstallIn64BitMode={#Arch}
MinVersion=10.0
OutputBaseFilename=WeTubeMusic-setup-{#AppVersion}{#Suffix}
Compression=lzma2/ultra
SolidCompression=yes
WizardStyle=modern
SetupIconFile=..\assets\icon\icon.ico
UninstallDisplayIcon={app}\{#AppExe}
CloseApplications=yes

#ifdef Arm64
[Messages]
; Setup shows this when the processor isn't allowed, and on ARM64 that only happens on an
; Intel or AMD PC, where the default "doesn't support this version of Windows" misleads (#117).
WindowsVersionNotSupported=This is the WeTube Music installer for Windows on ARM PCs, and this PC has an Intel or AMD processor.%n%nDownload WeTubeMusic-setup-{#AppVersion}.exe instead, the one without -arm64 in its name.
#endif

[Tasks]
Name: "desktopicon"; Description: "{cm:CreateDesktopIcon}"; GroupDescription: "{cm:AdditionalIcons}"; Flags: unchecked

[Files]
Source: "{#BinDir}\{#AppExe}"; DestDir: "{app}"; Flags: ignoreversion
Source: "..\README.md"; DestDir: "{app}"; Flags: ignoreversion
Source: "..\LICENSE"; DestDir: "{app}"; Flags: ignoreversion
; Settings › App icon's icons, where every user can read them, for the shortcuts below.
Source: "..\assets\icon\variants\*.ico"; DestDir: "{app}\icons"; Flags: ignoreversion

[Icons]
; With the app icon picked in Settings, so an update doesn't put the classic one back.
Name: "{group}\{#AppName}"; Filename: "{app}\{#AppExe}"; IconFilename: "{code:ShortcutIcon}"
Name: "{group}\Uninstall {#AppName}"; Filename: "{uninstallexe}"
Name: "{autodesktop}\{#AppName}"; Filename: "{app}\{#AppExe}"; IconFilename: "{code:ShortcutIcon}"; Tasks: desktopicon

[Registry]
; wetubemusic:// and wetube-music:// links (jam invites, themes).
; HKA is HKCU for per-user installs, HKLM for all-users. The installed app also re-registers itself under HKCU on launch
; (an all-users uninstall removes those in CurUninstallStepChanged).
Root: HKA; Subkey: "Software\Classes\wetube-music"; ValueType: string; ValueName: ""; ValueData: "URL:wetube-music Protocol"; Flags: uninsdeletekey
Root: HKA; Subkey: "Software\Classes\wetube-music"; ValueType: string; ValueName: "URL Protocol"; ValueData: ""
Root: HKA; Subkey: "Software\Classes\wetube-music\DefaultIcon"; ValueType: string; ValueName: ""; ValueData: """{app}\{#AppExe}"",0"
Root: HKA; Subkey: "Software\Classes\wetube-music\shell\open\command"; ValueType: string; ValueName: ""; ValueData: """{app}\{#AppExe}"" ""%1"""
Root: HKA; Subkey: "Software\Classes\wetubemusic"; ValueType: string; ValueName: ""; ValueData: "URL:wetubemusic Protocol"; Flags: uninsdeletekey
Root: HKA; Subkey: "Software\Classes\wetubemusic"; ValueType: string; ValueName: "URL Protocol"; ValueData: ""
Root: HKA; Subkey: "Software\Classes\wetubemusic\DefaultIcon"; ValueType: string; ValueName: ""; ValueData: """{app}\{#AppExe}"",0"
Root: HKA; Subkey: "Software\Classes\wetubemusic\shell\open\command"; ValueType: string; ValueName: ""; ValueData: """{app}\{#AppExe}"" ""%1"""
; Settings › General › Open when you sign in writes this value; it goes with the app.
Root: HKCU; Subkey: "Software\Microsoft\Windows\CurrentVersion\Run"; ValueType: none; ValueName: "wetube-music"; Flags: uninsdeletevalue dontcreatekey

[UninstallDelete]
; Installers downloaded by the in-app updater.
Type: filesandordirs; Name: "{userappdata}\wetube-music\data\updates"
; The app's own Start menu shortcut on an all-users install, for a custom app icon.
Type: files; Name: "{userprograms}\{#AppName}\{#AppName}.lnk"
Type: dirifempty; Name: "{userprograms}\{#AppName}"

[Run]
Filename: "{app}\{#AppExe}"; Description: "{cm:LaunchProgram,{#AppName}}"; Flags: nowait postinstall skipifsilent

[Code]
const
  // Settings › App icon's icons but Classic, as named in appicon.rs (a test checks).
  IconVariants = ',official,smilering,gear,wave,vinyl,lyrics,duet,kawarp,fluent,';

// The icon for the app's shortcuts: the one picked in Settings › App icon (the app saves its
// name in its data folder) when it's one of IconVariants and in {app}\icons, else the exe's
// own, the classic one. The app points its shortcuts at the same file (appicon.rs).
function ShortcutIcon(Param: String): String;
var
  Saved: AnsiString;
  Id, Ico: String;
begin
  Result := ExpandConstant('{app}\{#AppExe}');
  if not LoadStringFromFile(ExpandConstant('{userappdata}\wetube-music\data\app_icon'), Saved) then
    Exit;
  Id := Trim(String(Saved));
  // Only a name from the list: never a path, nor an icon an older version left behind.
  if (Id = '') or (Pos(',', Id) > 0) or (Pos(',' + Id + ',', IconVariants) = 0) then
    Exit;
  Ico := ExpandConstant('{app}\icons\') + Id + '.ico';
  if FileExists(Ico) then
    Result := Ico;
end;

// Removes the link scheme the app registered for this user at launch, if it still opens this
// install's exe: a per-user install beside this one has the same key.
procedure RemoveUserScheme(Scheme: String);
var
  Key, Command: String;
begin
  Key := 'Software\Classes\' + Scheme;
  if RegQueryStringValue(HKCU, Key + '\shell\open\command', '', Command)
    and (CompareText(Command, ExpandConstant('"{app}\{#AppExe}" "%1"')) = 0) then
    RegDeleteKeyIncludingSubkeys(HKCU, Key);
end;

procedure CurUninstallStepChanged(CurUninstallStep: TUninstallStep);
begin
  // A per-user install's own keys are those in [Registry], which go with it.
  if (CurUninstallStep <> usPostUninstall) or not IsAdminInstallMode then
    Exit;
  RemoveUserScheme('wetubemusic');
  RemoveUserScheme('wetube-music');
end;
