@echo off
title Make signing key
powershell.exe -NoProfile -ExecutionPolicy Bypass -File "%~dp0make-signing-key.ps1"
echo.
pause
