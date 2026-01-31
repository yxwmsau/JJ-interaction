@echo off
setlocal EnableDelayedExpansion

echo ========================================================
echo   Auto-Fix and Install diff-gaussian-rasterization
echo ========================================================

:: 1. Check Conda Environment
if "%CONDA_PREFIX%"=="" (
    echo [ERROR] CONDA_PREFIX is not set. Please activate your conda environment first.
    exit /b 1
)
echo [INFO] Active Conda Env: %CONDA_PREFIX%

:: 2. Determine CUDA_HOME location
:: Prefer Library folder in Conda Windows envs
if exist "%CONDA_PREFIX%\Library\include\cuda_runtime.h" (
    set "CUDA_HOME=%CONDA_PREFIX%\Library"
    echo [INFO] Found standard Conda structure.
) else if exist "%CONDA_PREFIX%\include\cuda_runtime.h" (
    :: Fallback for some toolkit installations
    set "CUDA_HOME=%CONDA_PREFIX%"
    echo [INFO] Found cuda_runtime.h in root include.
) else (
    echo [WARNING] cuda_runtime.h not found in obvious places.
    echo           Assuming Library folder and hoping setup.py finds it.
    set "CUDA_HOME=%CONDA_PREFIX%\Library"
)

echo [INFO] Setting CUDA_HOME to: !CUDA_HOME!
set "CUDA_HOME=!CUDA_HOME!"

:: 3. fix nvcc path
:: PyTorch searches CUDA_HOME/bin/nvcc.exe. If it's missing, copy it from base bin.
if not exist "!CUDA_HOME!\bin\nvcc.exe" (
    echo [CHECK] nvcc.exe not found in !CUDA_HOME!\bin
    if exist "%CONDA_PREFIX%\bin\nvcc.exe" (
        echo [FIX] Copying nvcc.exe from env root...
        if not exist "!CUDA_HOME!\bin" mkdir "!CUDA_HOME!\bin"
        copy "%CONDA_PREFIX%\bin\nvcc.exe" "!CUDA_HOME!\bin\" >nul
        copy "%CONDA_PREFIX%\bin\nvcc.profile" "!CUDA_HOME!\bin\" >nul 2>&1
        echo [FIX] Done.
    ) else (
        echo [ERROR] nvcc.exe not found anywhere! install cuda-toolkit first.
        exit /b 1
    )
) else (
    echo [OK] nvcc.exe exists in CUDA_HOME.
)

:: 4. Set Environment Variables for Build
set DISTUTILS_USE_SDK=1
set TORCH_CUDA_ARCH_LIST=7.0;7.5;8.0;8.6+PTX

echo.
echo [INFO] Starting Installation...
echo command: python -m pip install -v --no-build-isolation .\models\lgm\LGM-main\diff-gaussian-rasterization-main
python -m pip install -v --no-build-isolation .\models\lgm\LGM-main\diff-gaussian-rasterization-main

if %errorlevel% neq 0 (
    echo.
    echo [FAIL] Installation Failed.
    echo Check log for missing headers or compiler mismatch.
    exit /b %errorlevel%
)

echo.
echo [SUCCESS] Installation Completed Successfully!
endlocal
