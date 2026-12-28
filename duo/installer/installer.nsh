# DUO's additions to the electron-builder installer.

!define DUO_SERVICE "resources\bin\duo-service.exe"

# --- Closing a running DUO ---------------------------------------------------
# The stock check ends every program started from the install folder, which
# would include the VPN service and leave a half-open tunnel. Only the app is
# closed here; duo-service.exe then shuts the tunnel down properly.

# The program file of a running app cannot be opened for writing. Tried twice,
# because a virus scanner can hold a file for a moment too.
!macro duoIsRunning _RESULT
  StrCpy ${_RESULT} 0
  ${if} ${FileExists} "$INSTDIR\${APP_EXECUTABLE_FILENAME}"
    ${ForEach} $R8 1 2 + 1
      ClearErrors
      FileOpen $R9 "$INSTDIR\${APP_EXECUTABLE_FILENAME}" a
      ${ifNot} ${Errors}
        FileClose $R9
        StrCpy ${_RESULT} 0
        ${ExitFor}
      ${endif}
      StrCpy ${_RESULT} 1
      Sleep 400
    ${Next}
    ClearErrors
  ${endif}
!macroend

!macro customCheckAppRunning
  # Without administrator rights this process only starts its elevated copy,
  # and that one does the check.
  ${if} ${UAC_IsAdmin}
    !insertmacro duoIsRunning $R0
    ${if} $R0 == 1
      MessageBox MB_OKCANCEL|MB_ICONEXCLAMATION "DUO is running and will be closed. An active VPN connection will be disconnected." /SD IDOK IDOK duoClose
      Quit
      duoClose:
      DetailPrint "Closing DUO"
      ${ForEach} $R1 1 20 + 1
        nsExec::Exec `"$SYSDIR\taskkill.exe" /F /IM "${APP_EXECUTABLE_FILENAME}"`
        Pop $R0
        Sleep 500
        !insertmacro duoIsRunning $R0
        ${if} $R0 == 0
          ${ExitFor}
        ${endif}
      ${Next}
      ${if} $R0 == 1
        MessageBox MB_OK|MB_ICONSTOP "DUO could not be closed. Quit it from its icon next to the clock, then try again." /SD IDOK
        SetErrorLevel 2
        Quit
      ${endif}
    ${endif}
  ${endif}
!macroend

# --- Install -----------------------------------------------------------------

!macro customInit
  # Ignores /D and old locations: see the note in electron-builder.yml.
  StrCpy $INSTDIR "$PROGRAMFILES64\${APP_FILENAME}"
  # New installs suggest a desktop shortcut. Updates keep what is there.
  StrCpy $duoDesktop 1
  ${if} ${FileExists} "$INSTDIR\${APP_EXECUTABLE_FILENAME}"
  ${andIfNot} ${FileExists} "$DESKTOP\${SHORTCUT_NAME}.lnk"
    StrCpy $duoDesktop 0
  ${endif}
!macroend

!macro customPageAfterChangeDir
  !include nsDialogs.nsh
  Var duoDesktop
  Var duoDesktopBox

  Page custom duoOptions duoOptionsLeave

  Function duoOptions
    !insertmacro MUI_HEADER_TEXT "Install DUO" "Personal VPN for your own servers and the ones you have access to."
    nsDialogs::Create 1018
    Pop $0
    ${NSD_CreateLabel} 0 0 100% 36u "DUO will be installed for everyone who uses this PC. Setup also adds a small Windows service that opens and closes VPN tunnels, so DUO never needs administrator rights afterwards. It runs only while DUO is open or connected."
    Pop $0
    ${NSD_CreateLabel} 0 44u 100% 20u "The WireGuard engine is included. You do not need to install anything else."
    Pop $0
    ${NSD_CreateCheckbox} 0 72u 100% 12u "Create a &desktop shortcut"
    Pop $duoDesktopBox
    ${if} $duoDesktop == 1
      ${NSD_Check} $duoDesktopBox
    ${endif}
    nsDialogs::Show
  FunctionEnd

  Function duoOptionsLeave
    ${NSD_GetState} $duoDesktopBox $0
    ${if} $0 == ${BST_CHECKED}
      StrCpy $duoDesktop 1
    ${else}
      StrCpy $duoDesktop 0
    ${endif}
  FunctionEnd
!macroend

!macro customInstall
  ${if} $duoDesktop == 1
    CreateShortCut "$DESKTOP\${SHORTCUT_NAME}.lnk" "$appExe" "" "$appExe" 0 "" "" "${APP_DESCRIPTION}"
    WinShell::SetLnkAUMI "$DESKTOP\${SHORTCUT_NAME}.lnk" "${APP_ID}"
  ${else}
    Delete "$DESKTOP\${SHORTCUT_NAME}.lnk"
  ${endif}
  # A generic "run as administrator" tool that electron-builder adds for
  # self-updating apps. DUO has no use for it.
  Delete "$INSTDIR\resources\elevate.exe"
  ClearErrors

  DetailPrint "Installing the DUO VPN service"
  nsExec::ExecToStack `"$INSTDIR\${DUO_SERVICE}" install --client "$appExe"`
  Pop $0
  Pop $1
  ${if} $0 != 0
    MessageBox MB_OK|MB_ICONEXCLAMATION "DUO was installed, but its VPN service could not be set up. DUO will not be able to connect until this is fixed. Restart Windows and run Setup again.$\r$\n$\r$\n$1" /SD IDOK
    SetErrorLevel 3
  ${endif}
!macroend

# --- Uninstall ---------------------------------------------------------------

!macro customUnInstall
  # Disconnects, removes the tunnel, the service, its data, and the WireGuard
  # driver unless another WireGuard app uses it. Runs before files are deleted.
  DetailPrint "Removing the DUO VPN service"
  ${if} ${FileExists} "$INSTDIR\${DUO_SERVICE}"
    nsExec::ExecToStack `"$INSTDIR\${DUO_SERVICE}" uninstall`
    Pop $0
    Pop $1
    ${if} $0 != 0
      MessageBox MB_OK|MB_ICONSTOP "The DUO VPN service could not be removed, so nothing else was deleted. Restart Windows and try again.$\r$\n$\r$\n$1" /SD IDOK
      SetErrorLevel 2
      Abort
    ${endif}
  ${endif}

  ${ifNot} ${isUpdated}
    WinShell::UninstShortcut "$DESKTOP\${SHORTCUT_NAME}.lnk"
    Delete "$DESKTOP\${SHORTCUT_NAME}.lnk"

    # "Launch on Windows startup", for every signed-in user, if it is ours.
    StrLen $R3 "$INSTDIR\"
    StrCpy $R0 0
    ${Do}
      EnumRegKey $R1 HKU "" $R0
      ${if} $R1 == ""
        ${ExitDo}
      ${endif}
      IntOp $R0 $R0 + 1
      ReadRegStr $R2 HKU "$R1\Software\Microsoft\Windows\CurrentVersion\Run" "DUO"
      StrCpy $R4 $R2 1
      ${if} $R4 == '"'
        StrCpy $R2 $R2 "" 1
      ${endif}
      StrCpy $R4 $R2 $R3
      ${if} $R4 == "$INSTDIR\"
        DeleteRegValue HKU "$R1\Software\Microsoft\Windows\CurrentVersion\Run" "DUO"
        DeleteRegValue HKU "$R1\Software\Microsoft\Windows\CurrentVersion\Explorer\StartupApproved\Run" "DUO"
      ${endif}
    ${Loop}

    MessageBox MB_YESNO|MB_ICONQUESTION|MB_DEFBUTTON2 "Also delete your saved servers and settings?$\r$\n$\r$\nThis includes the private keys DUO stores for your Windows account. Choose No if you plan to install DUO again." /SD IDNO IDNO duoKeepData
      SetShellVarContext current
      RMDir /r "$APPDATA\${APP_FILENAME}"
      SetShellVarContext all
    duoKeepData:
    ClearErrors
  ${endif}
!macroend
