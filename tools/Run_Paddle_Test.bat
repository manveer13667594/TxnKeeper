@echo off
setlocal
cd /d "%~dp0"
title Paddle OCR test
echo ==========================================
echo   Paddle OCR test (one click)
echo   First run downloads about 200-300 MB.
echo ==========================================
echo.

where python >nul 2>nul
if errorlevel 1 (
    echo Python was not found. Install it from python.org and tick "Add Python to PATH", then double-click this file again.
    pause
    exit /b 1
)

if not exist "benchmark_paddle.py" (
    echo benchmark_paddle.py must be in the same folder as this file. Put both in the project's tools folder.
    pause
    exit /b 1
)

echo Installing what is needed (only slow the first time) ...
python -m pip install --quiet onnxruntime numpy pillow pyyaml datasets huggingface_hub
if errorlevel 1 (
    echo Install failed. Check your internet connection and run again.
    pause
    exit /b 1
)

echo.
echo Running the test on 500 receipt crops ...
python benchmark_paddle.py --n 500 --out "%~dp0results" --install-assets "%~dp0..\app\src\main\assets\ppocr"
if errorlevel 1 (
    echo.
    echo The test stopped with an error. Copy the text above and send it to me.
    pause
    exit /b 1
)

echo.
echo Done. Opening the results folder.
start "" "%~dp0results"
pause