param(
    [string]$ListenHost = "0.0.0.0",
    [int]$Port = 38000,
    [switch]$Detached
)

$ErrorActionPreference = "Stop"

$repoRoot = Split-Path -Parent $PSScriptRoot
$serverDir = Join-Path $repoRoot "server"

# Prefer explicit override, otherwise use the active python on PATH.
# This keeps the script portable across machines.
$pythonExe = $env:PYTHON_EXE
if (-not $pythonExe) {
    $pythonExe = "python"
}

Write-Host "RepoRoot:   $repoRoot"
Write-Host "ServerDir:  $serverDir"
Write-Host "Python:     $pythonExe"
Write-Host "Bind:       http://$ListenHost`:$Port"
Write-Host "Emulator:   http://10.0.2.2:$Port"  # Android emulator -> host loopback

# Reduce "local requests go through proxy" surprises.
$env:NO_PROXY = "127.0.0.1,localhost,10.0.2.2"
$env:PYTHONUNBUFFERED = "1"

# Prefer local HF cache to avoid network-only model/pipeline loading failures.
if (-not $env:HF_HOME) {
    $candidateHfHome = "E:\hf_cache"
    if (Test-Path $candidateHfHome) {
        $env:HF_HOME = $candidateHfHome
    }
}
if (-not $env:HUGGINGFACE_HUB_CACHE) {
    if ($env:HF_HOME) {
        $env:HUGGINGFACE_HUB_CACHE = Join-Path $env:HF_HOME "hub"
    }
}

# Force selector/depth HF models to repo-local copies when present.
$localSiglip = Join-Path $repoRoot "models\siglip-base-patch16-224"
if (Test-Path $localSiglip) {
    $env:VIEW_SELECTOR_SEMANTIC_MODEL = $localSiglip
}

$localDepthHf = Join-Path $repoRoot "models\depth-anything-v2-small-hf"
if (Test-Path $localDepthHf) {
    $env:DEPTH_MODEL_HF = $localDepthHf
}

Push-Location $serverDir
try {
    $uvicornArgs = @(
        "-X", "faulthandler",
        "-m", "uvicorn",
        "app.main:app",
        "--app-dir", $serverDir,
        "--host", $ListenHost,
        "--port", "$Port",
        "--log-level", "info"
    )

    if ($Detached) {
        $ts = Get-Date -Format "yyyyMMdd_HHmmss"
        $out = Join-Path $serverDir "uvicorn_${Port}_$ts.out.log"
        $err = Join-Path $serverDir "uvicorn_${Port}_$ts.err.log"

        $p = Start-Process -FilePath $pythonExe -WorkingDirectory $serverDir -ArgumentList $uvicornArgs -RedirectStandardOutput $out -RedirectStandardError $err -PassThru
        Write-Host "Started (detached). PID: $($p.Id)"
        Write-Host "Logs: $out"
        Write-Host "Errs: $err"
        return
    }

    & $pythonExe @uvicornArgs
}
finally {
    Pop-Location
}
