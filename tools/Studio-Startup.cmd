@echo off
setlocal DisableDelayedExpansion
pushd "%~dp0" || exit /b 1
if not exist "Studio.cmd" exit /b 1
echo Studio - Windows sign-in settings for the current user
echo [1] Start Studio.cmd at sign-in (uses the persistent Studio profile)
echo [2] Remove this Studio sign-in shortcut
echo [3] Cancel
set "STUDIO_SIGNIN=%~1"
if /I "%STUDIO_SIGNIN%"=="--enable" goto install
if /I "%STUDIO_SIGNIN%"=="--disable" goto remove
choice /C 123 /N /M "Select 1, 2 or 3: "
if errorlevel 3 exit /b 0
if errorlevel 2 goto remove
if errorlevel 1 goto install
exit /b 1
:install
set "STUDIO_SIGNIN=install"
goto apply
:remove
set "STUDIO_SIGNIN=remove"
:apply
set "STUDIO_FOLDER=%CD%"
powershell.exe -NoProfile -NonInteractive -Command "$ErrorActionPreference='Stop'; $dir=[Environment]::GetFolderPath('Startup'); $file=Join-Path $dir 'OpenPnP-Studio-v41.lnk'; $target=Join-Path $env:STUDIO_FOLDER 'Studio.cmd'; $shell=New-Object -ComObject WScript.Shell; $link=$shell.CreateShortcut($file); if ((Test-Path -LiteralPath $file) -and ($link.TargetPath -ne $target)) {throw 'A different Studio shortcut exists. Check your Startup folder.'}; if ($env:STUDIO_SIGNIN -eq 'install') { $link.TargetPath=$target; $link.WorkingDirectory=$env:STUDIO_FOLDER; $link.Description='OpenPnP Studio v4.1'; $link.Save(); if (!(Test-Path -LiteralPath $file)) {throw 'Shortcut was not created'}; Write-Host 'Enabled.' } else { if (Test-Path -LiteralPath $file) { Remove-Item -LiteralPath $file }; Write-Host 'Disabled.' }"
set "RC=%ERRORLEVEL%"
popd
if "%~1"=="" pause
exit /b %RC%
