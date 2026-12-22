@echo off
cd /d "%~dp0"
start "" "MAHLIN-Server\MAHLIN-Server.exe"
timeout /t 3 /nobreak >nul
start "" "http://127.0.0.1:8787/"
echo Username: mahlin
echo Password file: %LOCALAPPDATA%\MAHLIN\Server\dashboard-password.txt
pause
