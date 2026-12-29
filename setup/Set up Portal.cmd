@echo off
title Portal setup
powershell.exe -NoProfile -ExecutionPolicy Bypass -File "%~dp0setup-portal.ps1"
echo.
pause
