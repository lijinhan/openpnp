@echo off
setlocal DisableDelayedExpansion
if "%~2"=="" goto usage
set "J=java.exe"
if exist "%~dp0runtime\bin\java.exe" set "J=%~dp0runtime\bin\java.exe"
"%J%" -Djava.awt.headless=true -Dfile.encoding=UTF-8 -cp "%~dp0openpnp-gui-0.0.1-alpha-SNAPSHOT.jar" org.openpnp.studio.pick.PickBench "%~1" "%~f2"
exit /b %ERRORLEVEL%
:usage
echo Usage: Pick-Bench.cmd [examples^|score^|pairs^|inspect] directory
exit /b 2
