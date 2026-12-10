@echo off
rem Entry point for the toolchain installer. The PowerShell process runs with a
rem process-scoped execution policy so nothing in the system policy is changed.
rem Optional first argument: toolchain root (default F:\Programs\android-build-tools).
powershell -NoProfile -ExecutionPolicy Bypass -File "%~dp0setup_toolchain.ps1" -Dest "%~1"
exit /b %ERRORLEVEL%
