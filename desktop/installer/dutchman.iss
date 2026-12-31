; The Windows setup, built by .github/workflows/pc.yml: iscc /DVersion=1.2.0 /DSource=... /DName=... dutchman.iss
; For this Windows user only, so it needs no administrator. Installing again replaces the old version.

[Setup]
AppId={{6C0F6D3B-7D0E-4E0B-9B53-2F2B6C1C7A55}
AppName=Dutchman
AppVersion={#Version}
AppVerName=Dutchman {#Version}
AppPublisher=Shinibourne
AppPublisherURL=https://github.com/Shinibourne/Dutchman
VersionInfoVersion={#Version}
PrivilegesRequired=lowest
DefaultDirName={localappdata}\Programs\Dutchman
DisableProgramGroupPage=yes
DisableDirPage=auto
ArchitecturesAllowed=x64compatible
ArchitecturesInstallIn64BitMode=x64compatible
MinVersion=10.0
Compression=lzma2/max
SolidCompression=yes
WizardStyle=modern
SetupIconFile=..\icons\dutchman.ico
UninstallDisplayIcon={app}\Dutchman.exe
CloseApplications=yes
RestartApplications=no
OutputDir={#Out}
OutputBaseFilename={#Name}

[Tasks]
Name: desktopicon; Description: "Put an icon on the desktop"; Flags: unchecked

[InstallDelete]
; Files of the old version that the new one no longer has.
Type: filesandordirs; Name: "{app}\app"
Type: filesandordirs; Name: "{app}\runtime"

[Files]
Source: "{#Source}\*"; DestDir: "{app}"; Flags: recursesubdirs createallsubdirs ignoreversion

[Icons]
Name: "{autoprograms}\Dutchman"; Filename: "{app}\Dutchman.exe"
Name: "{autodesktop}\Dutchman"; Filename: "{app}\Dutchman.exe"; Tasks: desktopicon

[Run]
Filename: "{app}\Dutchman.exe"; Description: "Open Dutchman"; Flags: nowait postinstall skipifsilent

[UninstallDelete]
; Posters and half-watched streams. The stash, history and settings in {userappdata}\Dutchman stay.
Type: filesandordirs; Name: "{localappdata}\Dutchman\cache"
