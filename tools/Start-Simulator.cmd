@echo off
setlocal DisableDelayedExpansion
pushd "%~dp0" || exit /b 1
call Studio.cmd --demo
set "RC=%ERRORLEVEL%"
popd
exit /b %RC%
