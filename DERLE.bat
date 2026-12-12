@echo off
cd /d "%~dp0"
call gradlew.bat build
if errorlevel 1 (
  echo.
  echo HATA: yukaridaki kirmizi yazilari Claude'e gonder.
) else (
  echo.
  echo TAMAM! Mod dosyan build\libs klasorunde.
)
pause
