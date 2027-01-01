@echo off
setlocal DisableDelayedExpansion
pushd "%~dp0" || exit /b 1
set "STUDIO_JAVA=java.exe"
if exist "runtime\bin\java.exe" set "STUDIO_JAVA=%CD%\runtime\bin\java.exe"
set "STUDIO_CONFIG=%USERPROFILE%\.openpnp2-studio-v41"
if /I "%~1"=="--simulator" goto :temporary
if /I "%~1"=="--demo" goto :temporary
goto :launch

:temporary
set "STUDIO_CONFIG=%TEMP%\OpenPnP-V41-%RANDOM%-%RANDOM%"
mkdir "%STUDIO_CONFIG%" || exit /b 1
echo Offline simulator. Temporary profile:
echo "%STUDIO_CONFIG%"
if /I "%~1"=="--demo" (
    copy /b "examples\studio-v41-layout.properties" "%STUDIO_CONFIG%\studio-v41-layout.properties" >nul || exit /b 1
)
:launch
if not exist "runtime\bin\java.exe" (
    where java.exe >nul 2>&1 || (echo Java 17 is required. & pause & exit /b 1)
)
"%STUDIO_JAVA%" --add-opens=java.base/java.lang=ALL-UNNAMED --add-opens=java.desktop/java.awt=ALL-UNNAMED --add-opens=java.desktop/java.awt.color=ALL-UNNAMED -Dfile.encoding=UTF-8 -Dopenpnp.studio.zh=true -Dopenpnp.studio=true -Dopenpnp.startupTiming=true "-DconfigDir=%STUDIO_CONFIG%" -jar openpnp-gui-0.0.1-alpha-SNAPSHOT.jar
set "RC=%ERRORLEVEL%"
if not "%RC%"=="0" pause
popd
exit /b %RC%
