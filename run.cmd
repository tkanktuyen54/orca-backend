@echo off
setlocal DisableDelayedExpansion
set "ORCA_BACKEND_LAUNCHER=%LOCALAPPDATA%\Orca\orca-backend\run-backend.ps1"
if not exist "%ORCA_BACKEND_LAUNCHER%" (
    echo Local Orca backend setup is missing under "%LOCALAPPDATA%\Orca\orca-backend". 1>&2
    exit /b 1
)
"%SystemRoot%\System32\WindowsPowerShell\v1.0\powershell.exe" -NoLogo -NoProfile -NonInteractive -ExecutionPolicy RemoteSigned -File "%ORCA_BACKEND_LAUNCHER%" -ProjectDirectory "%~dp0."
exit /b %ERRORLEVEL%
