@echo off
setlocal DisableDelayedExpansion
set "EXE=%~f1"
if not defined EXE if exist "%~dp0OpenPnP.exe" set "EXE=%~dp0OpenPnP.exe"
if not defined EXE if exist "%ProgramFiles%\OpenPnP\OpenPnP.exe" set "EXE=%ProgramFiles%\OpenPnP\OpenPnP.exe"
if not defined EXE if exist "%LOCALAPPDATA%\OpenPnP\OpenPnP.exe" set "EXE=%LOCALAPPDATA%\OpenPnP\OpenPnP.exe"
if not defined EXE goto :usage
if not exist "%EXE%" goto :usage
for %%I in ("%EXE%") do set "APPDIR=%%~dpI"
for %%I in ("%EXE%") do if /i not "%%~nxI"=="OpenPnP.exe" goto :usage
if not exist "%~dp0startup-probe.jar" goto :badkit
set "PROBE=%~dp0startup-probe.jar"
for %%I in ("%PROBE%") do set "PROBE=%%~fsI"
:chooseName
set "RUNID=%RANDOM%-%RANDOM%"
set "REPORT=%~dp0startup-%RUNID%.txt"
set "MARKER=%~dp0startup-%RUNID%.marker"
if exist "%REPORT%" goto :chooseName
if exist "%MARKER%" goto :chooseName
echo Starting OpenPnP with the startup probe for this run only...
echo Output: "%REPORT%"
type nul > "%MARKER%"
if not exist "%MARKER%" goto :badkit
start "" /D "%APPDIR%." "%EXE%" "-J-javaagent:%PROBE%=%RUNID%"
if errorlevel 1 goto :failed
for /l %%I in (1,1,150) do (
    if exist "%REPORT%" (
        findstr /b /c:"status=" "%REPORT%" >nul 2>nul
        if not errorlevel 1 goto :ready
    )
    timeout /t 1 /nobreak >nul
)
:failed
if exist "%MARKER%" del "%MARKER%"
echo No complete result. Close OpenPnP and check README.md.
if exist "%REPORT%" start "" notepad.exe "%REPORT%"
pause
exit /b 1
:ready
if exist "%MARKER%" del "%MARKER%"
start "" notepad.exe "%REPORT%"
exit /b 0
:usage
echo Close OpenPnP, then drag the installed OpenPnP.exe onto this BAT file.
echo Do not use a shortcut or the installer.
pause
exit /b 1
:badkit
echo Extract the full kit into a writable folder and keep the JAR with this BAT.
pause
exit /b 1
