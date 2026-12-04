@echo off
setlocal
cd /d "%~dp0\desktop"
echo Building Wraith Loader (Electron) Windows installer...
echo Requirements: Node.js 18+ and a JDK 21 (JAVA_HOME set).
if not exist node_modules (
  echo Installing dependencies...
  call npm install || goto :fail
)
call npm run dist || goto :fail
echo.
echo Done. Look in desktop\dist for the Wraith Loader Setup .exe installer.
pause
exit /b 0
:fail
echo.
echo Build failed. Check the messages above.
pause
exit /b 1
