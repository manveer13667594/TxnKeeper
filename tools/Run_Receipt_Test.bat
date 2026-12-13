@echo off
setlocal
cd /d "%~dp0"
title Full receipt test
echo ==========================================
echo   Full receipt test (two passes, a few minutes)
echo ==========================================
echo.
where python >nul 2>nul
if errorlevel 1 (
    echo Python was not found. Install it from python.org and tick "Add Python to PATH".
    pause
    exit /b 1
)
echo Paste the path of the folder that contains the images, gdt and info_data folders,
echo for example  C:\Users\manve\Downloads\archive\fullDataset
echo then press Enter.
set /p DATA=Folder:
set DATA=%DATA:"=%
if not exist "%DATA%" (
    echo That folder does not exist.
    pause
    exit /b 1
)
echo.
echo Installing what is needed ...
python -m pip install --quiet onnxruntime numpy pillow scipy
if errorlevel 1 (
    echo Install failed. Check your internet connection and run again.
    pause
    exit /b 1
)
echo.
echo Pass 1: detector longest side 960 (what the app uses now)
python benchmark_receipts.py --data "%DATA%" --n 60 --det-max 960 --out "%~dp0results_full_960"
if errorlevel 1 goto failed
echo.
echo Pass 2: detector longest side 1600
python benchmark_receipts.py --data "%DATA%" --n 60 --det-max 1600 --out "%~dp0results_full_1600"
if errorlevel 1 goto failed
echo.
echo Done. Opening the results folder.
start "" "%~dp0"
pause
exit /b 0
:failed
echo.
echo The test stopped with an error. Copy the text above and send it to me.
pause
exit /b 1