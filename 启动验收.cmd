@echo off
setlocal
set "LAB_AI_ENABLED=false"
echo Offline acceptance environment. Wait for LAB_READY and visit http://127.0.0.1:18087/
cd /d "%~dp0"
if not exist "backend\target\lab-1.0.0.jar" if not exist "demo\lab-1.0.0.jar" (
  echo Please build from source using deploy\build.ps1 first.
  pause
  exit /b 1
)
powershell.exe -NoProfile -ExecutionPolicy RemoteSigned -File "%~dp0deploy\qa.ps1"
if errorlevel 1 pause
endlocal
