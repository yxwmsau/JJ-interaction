@echo off
setlocal EnableDelayedExpansion

echo ========================================================
echo   Ultimate Install Script for diff-gaussian-rasterization
echo ========================================================

:: --- 0. Root Cause Fix: Try to switch to VS 2019 Toolset (v142) ---
:: CUDA 11.8 works best with MSVC v142 (VS 2019). VS 2022 (v143) is too new.
:: We check if v142 is installed and force it.

set "VS_INSTALLER_PATH=C:\Program Files (x86)\Microsoft Visual Studio\Installer\vswhere.exe"
start /wait "" "%VS_INSTALLER_PATH%" -latest -products * -requires Microsoft.VisualStudio.Component.VC.Tools.x86.x64 -property installationPath > vs_path.txt
set /p VS_PATH=<vs_path.txt
del vs_path.txt

if not defined VS_PATH (
    echo [WARNING] Could not find Visual Studio automatically. 
    echo Assuming standard BuildTools path...
    set "VS_PATH=C:\Program Files (x86)\Microsoft Visual Studio\2022\BuildTools"
)

echo [INFO] Detected VS Path: "%VS_PATH%"

:: Check for v142 specific folder pattern
set "V142_FOUND=0"
if exist "%VS_PATH%\VC\Tools\MSVC\14.2*" set "V142_FOUND=1"

if "!V142_FOUND!"=="1" (
    echo [INFO] Found MSVC v142 - VS 2019 Toolset. Switching...
    call "%VS_PATH%\VC\Auxiliary\Build\vcvars64.bat" -vcvars_ver=14.2
    if !errorlevel! equ 0 (
        echo [SUCCESS] Switched to v142 toolset.
    ) else (
        echo [WARNING] Failed to switch to v142. Continuing with current...
    )
) else (
    echo [WARNING] MSVC v142 Toolset NOT found.
    echo ---------------------------------------------------------------------
    echo [CRITICAL] You are using VS 2022 - v14.3+. This causes constant errors.
    echo [SOLUTION] Open Visual Studio Installer - Modify - Individual Components
    echo            Search for "MSVC v142 - VS 2019 C++ x64/x86 build tools"
    echo            Install it, then run this script again.
    echo ---------------------------------------------------------------------
    pause
)

:: 1. Check for MSVC Compiler (Crucial)
where cl >nul 2>&1
if %errorlevel% neq 0 (
    echo [ERROR] cl.exe not found!
    echo You are NOT in the 'x64 Native Tools Command Prompt'.
    echo Please close this window, open 'x64 Native Tools Command Prompt for VS 2022',
    echo navigate back here, and run this script again.
    pause
    exit /b 1
)

:: 2. Force set CUDA_HOME to official toolkit
set "OFFICIAL_CUDA=C:\Program Files\NVIDIA GPU Computing Toolkit\CUDA\v11.8"

if not exist "%OFFICIAL_CUDA%\bin\nvcc.exe" (
    echo [ERROR] Could not find official CUDA 11.8 at:
    echo %OFFICIAL_CUDA%
    echo Please install CUDA Toolkit 11.8 from NVIDIA website.
    pause
    exit /b 1
)

set "CUDA_HOME=%OFFICIAL_CUDA%"
set "CUDA_PATH=%OFFICIAL_CUDA%"
set "PATH=%OFFICIAL_CUDA%\bin;%PATH%"

echo [INFO] CUDA_HOME: %CUDA_HOME%
echo [INFO] cl.exe path:
where cl
echo [INFO] nvcc version:
nvcc --version

:: 3. Clean previous builds (Fixes many weird errors)
echo [INFO] Cleaning compilation cache...
if exist "models\lgm\LGM-main\diff-gaussian-rasterization-main\build" (
    rmdir /s /q "models\lgm\LGM-main\diff-gaussian-rasterization-main\build"
)

:: 4. Install Build Dependencies (Ninja + Numpy Fix)
echo [INFO] Upgrading/Fixing pip, setuptools and numpy...
python -m pip install --upgrade pip setuptools wheel
python -m pip install "numpy<2.0.0" ninja

:: 5. Set Environment Variables
set DISTUTILS_USE_SDK=1
set TORCH_CUDA_ARCH_LIST=7.0;7.5;8.0;8.6+PTX

:: 6. Run Install
echo.
echo [INFO] Starting Compilation...
cd .\models\lgm\LGM-main\diff-gaussian-rasterization-main
python -m pip install . -v --no-build-isolation

if %errorlevel% neq 0 (
    echo.
    echo [FAIL] Installation Failed.
    echo Please check the error log above.
    echo Common fix: Ensure you launch from x64 Native Tools Command Prompt.
    exit /b %errorlevel%
)

echo.
echo [SUCCESS] Installation Completed!
cd ..\..\..\..
endlocal
