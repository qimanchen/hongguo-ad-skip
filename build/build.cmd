@echo off
rem Entry point for the release build. The PowerShell process runs with a
rem process-scoped execution policy so nothing in the system policy is changed.
rem Optional first argument: toolchain root (default F:\Programs\android-build-tools).
powershell -NoProfile -ExecutionPolicy Bypass -File "%~dp0build.ps1" -Tools "%~1"
exit /b %ERRORLEVEL%
