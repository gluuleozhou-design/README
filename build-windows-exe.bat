@echo off
setlocal
cd /d "%~dp0"
echo Building Wraith Loader Windows installer...
echo Requirements: JDK 21 and WiX Toolset 3.x on PATH.
call gradlew.bat :gui:packageWindowsExe
if errorlevel 1 (
  echo.
  echo Build failed. Check the error messages above.
  pause
  exit /b 1
)
echo.
echo Done. Look in gui\build\windows-exe for the Wraith Loader .exe installer.
pause
