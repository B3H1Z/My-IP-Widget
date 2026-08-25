@echo off
setlocal
cd /d "%~dp0"

set "PYTHON_COMMAND="
where py >nul 2>&1
if not errorlevel 1 set "PYTHON_COMMAND=py -3"

if not defined PYTHON_COMMAND (
    where python >nul 2>&1
    if not errorlevel 1 set "PYTHON_COMMAND=python"
)

if not defined PYTHON_COMMAND (
    echo Python 3 was not found on this computer.
    echo Install Python 3 from https://www.python.org/downloads/windows/
    echo During installation, enable "Add Python to PATH", then run this file again.
    pause
    exit /b 1
)

if not exist ".venv\Scripts\python.exe" (
    echo Creating an isolated build environment...
    %PYTHON_COMMAND% -m venv .venv
    if errorlevel 1 goto :error
)

echo Installing build dependencies...
".venv\Scripts\python.exe" -m pip install --disable-pip-version-check requests Pillow pystray darkdetect pyinstaller
if errorlevel 1 goto :error

echo Building the standalone Windows executable...
".venv\Scripts\python.exe" -m PyInstaller ^
    --noconfirm ^
    --clean ^
    --onefile ^
    --windowed ^
    --name "MyIP-Widget" ^
    --icon "assets\images\icon.ico" ^
    --add-data "assets:assets" ^
    main.py
if errorlevel 1 goto :error

echo.
echo Build complete:
echo %CD%\dist\MyIP-Widget.exe
pause
exit /b 0

:error
echo.
echo The executable could not be built. Copy the error shown above and send it
echo to me so we can diagnose it together.
pause
exit /b 1
