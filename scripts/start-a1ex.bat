@echo off
setlocal
powershell -NoProfile -ExecutionPolicy Bypass -File "%~dp0launch-a1ex.ps1" %*
if errorlevel 1 pause
endlocal
