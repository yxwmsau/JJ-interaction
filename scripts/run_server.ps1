param(
    [string]$ListenHost = "0.0.0.0",
    [int]$Port = 8000,
    [switch]$Detached
)

$ErrorActionPreference = "Stop"

$repoRoot = Split-Path -Parent $PSScriptRoot
$serverDir = Join-Path $repoRoot "server"

# Prefer the standalone Python install (more predictable than conda base on many Windows setups).
$preferredPython = "C:\Users\destiny\AppData\Local\Programs\Python\Python39\python.exe"
if (Test-Path $preferredPython) {
    $pythonExe = $preferredPython
} else {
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
