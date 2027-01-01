@echo off
setlocal DisableDelayedExpansion
pushd "%~dp0"
where java.exe >nul 2>&1 || (echo Java 17 is required. & pause & exit /b 1)
java.exe --add-opens=java.base/java.lang=ALL-UNNAMED --add-opens=java.desktop/java.awt=ALL-UNNAMED --add-opens=java.desktop/java.awt.color=ALL-UNNAMED -Dfile.encoding=UTF-8 -Dopenpnp.studio.zh=true -Dopenpnp.studio=true -Dopenpnp.startupTiming=true "-DconfigDir=%USERPROFILE%\.openpnp2-studio-v41" -jar openpnp-gui-0.0.1-alpha-SNAPSHOT.jar
if errorlevel 1 pause
popd
