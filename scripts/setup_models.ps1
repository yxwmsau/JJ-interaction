<#
RealityLink - 模型下载脚本 (Windows)

以当前 server 代码实现为准：默认下载“真正会被已实现接口使用”的模型。

Profiles:
  - runtime (default): BiRefNet + Qwen2-VL
    - full: 下载“项目规划内”的模型（每个功能模块选择一种模型）：
                    BiRefNet + Qwen2-VL + Depth Anything V3 + Zero123++ + AutoGLM (+ LGM占位目录)

Env vars:
  - MODEL_DIR            模型根目录（默认 <repo>/models）
  - HF_ENDPOINT          Hugging Face 镜像（如 https://hf-mirror.com）
    - HF_FORCE_DOWNLOAD    设为 1 可对所有下载追加 --force-download（更慢但更稳）
  - HF_SKIP_GATED        默认跳过 gated(403) 模型；设为 0 代表遇到 gated 直接失败
  - HF_MAX_RETRIES       默认 3
  - HF_MAX_WORKERS       默认 2
  - RL_MODEL_PROFILE     runtime / full
  - QWEN2VL_REPO         默认 Qwen/Qwen2-VL-2B-Instruct
    - DEPTH_V3_REPO        可选：Depth Anything v3 的 Hugging Face repo_id（如果你有可用的 repo_id 才设置）
#>

$ErrorActionPreference = 'Stop'

# Ensure UTF-8 output to avoid UnicodeEncodeError in some CLIs (e.g. huggingface_hub
# printing emojis like "⚠️" under GBK / cp936).
try {
    $utf8 = New-Object System.Text.UTF8Encoding $false
    [Console]::OutputEncoding = $utf8
    $OutputEncoding = $utf8
} catch {
    # best-effort only
}

# Force Python UTF-8 mode for child processes
$env:PYTHONUTF8 = '1'
$env:PYTHONIOENCODING = 'utf-8'

Write-Host "=========================================="
Write-Host "RealityLink - model download (Windows)"
Write-Host "=========================================="

$repoRoot = Resolve-Path (Join-Path $PSScriptRoot '..')

$modelDir = if ($env:MODEL_DIR -and $env:MODEL_DIR.Trim()) {
    $env:MODEL_DIR
} else {
    Join-Path $repoRoot 'models'
}

New-Item -ItemType Directory -Path $modelDir -Force | Out-Null

# By default, skip gated/restricted Hugging Face repos (403 / GatedRepoError)
# so the script can continue downloading other public models.
# Set env var HF_SKIP_GATED=0 to disable this behavior.
$skipGated = $true
if ($env:HF_SKIP_GATED) {
    $v = $env:HF_SKIP_GATED.ToLowerInvariant().Trim()
    if ($v -in @('0', 'false', 'no', 'off')) {
        $skipGated = $false
    }
}

function Require-Command {
    param(
        [Parameter(Mandatory=$true)][string]$Name,
        [Parameter(Mandatory=$true)][string]$Hint
    )

    if (-not (Get-Command $Name -ErrorAction SilentlyContinue)) {
        throw "Missing command: $Name. $Hint"
    }
}

Require-Command -Name 'python' -Hint 'Install Python 3 and ensure `python` is in PATH.'

if (-not (Get-Command 'huggingface-cli' -ErrorAction SilentlyContinue)) {
    Write-Host "Installing huggingface_hub (for huggingface-cli)..."
    & python -m pip install -U huggingface_hub
}

function Invoke-HFDownload {
    param(
        [Parameter(Mandatory=$true)][string]$Repo,
        [Parameter(Mandatory=$true)][string]$LocalDir,
        [switch]$Optional,
        [int]$MaxRetries = 3,
        [int]$MaxWorkers = 2
    )

    $forceDownload = $false
    if ($env:HF_FORCE_DOWNLOAD) {
        $v = $env:HF_FORCE_DOWNLOAD.ToLowerInvariant().Trim()
        if ($v -in @('1', 'true', 'yes', 'on')) {
            $forceDownload = $true
        }
    }

    $args = @(
        'download', $Repo,
        '--local-dir', $LocalDir,
        '--local-dir-use-symlinks', 'False',
        '--max-workers', "$MaxWorkers"
    )

    $useForceThisAttempt = $forceDownload
    $printedForceHint = $false

    # In Windows PowerShell 5.1, any stderr output from native commands is wrapped
    # as a non-terminating error record. With $ErrorActionPreference='Stop', that
    # would terminate the script even if the process exits with code 0.
    # Temporarily relax error handling for the native call and rely on exit code.
    $output = $null
    $exitCode = $null
    $text = ''
    $isGated = $false

    for ($attempt = 1; $attempt -le $MaxRetries; $attempt++) {
        $callArgs = $args
        if ($useForceThisAttempt) {
            $callArgs = $callArgs + @('--force-download')
            if (-not $printedForceHint) {
                Write-Host "  huggingface-cli $($callArgs -join ' ')"
                $printedForceHint = $true
            }
        } else {
            Write-Host "  huggingface-cli $($callArgs -join ' ')"
        }

        $oldEap = $ErrorActionPreference
        $ErrorActionPreference = 'Continue'
        try {
            $output = & huggingface-cli @callArgs 2>&1
            $exitCode = $LASTEXITCODE
        } finally {
            $ErrorActionPreference = $oldEap
        }

        if ($exitCode -eq 0) {
            return
        }

        $text = ($output | Out-String)
        $isGated = ($text -match 'GatedRepoError') -or ($text -match 'Access to model .* is restricted') -or ($text -match 'You must be logged in') -or ($text -match '\b403\b')

        if ($isGated) {
            break
        }

        # If a file was partially downloaded, huggingface_hub will raise:
        # "OSError: Consistency check failed ... (filename)".
        # Recover by deleting the bad file and retrying with --force-download.
        $isConsistencyError = ($text -match 'Consistency check failed') -or ($text -match 'force_download=True')
        if ($isConsistencyError -and -not $useForceThisAttempt) {
            $badFile = $null
            if ($text -match 'Consistency check failed:.*\(([^\)]+)\)') {
                $badFile = $Matches[1]
            }

            if ($badFile) {
                $badPath = Join-Path $LocalDir $badFile
                $badTmp = $badPath + '.incomplete'
                Write-Host "  Detected partial/corrupted file: $badFile"
                if (Test-Path $badPath) {
                    Write-Host "  Removing corrupted file: $badPath"
                    Remove-Item -Path $badPath -Force -ErrorAction SilentlyContinue
                }
                if (Test-Path $badTmp) {
                    Remove-Item -Path $badTmp -Force -ErrorAction SilentlyContinue
                }
            } else {
                Write-Host "  Detected consistency check failure; retrying with --force-download..."
            }

            $useForceThisAttempt = $true
            if ($attempt -lt $MaxRetries) {
                continue
            }
        }

        $isTransient = ($text -match 'ChunkedEncodingError') -or
            ($text -match 'IncompleteRead') -or
            ($text -match 'Connection broken') -or
            ($text -match 'Read timed out') -or
            ($text -match 'ConnectionError') -or
            ($text -match 'RemoteDisconnected') -or
            ($text -match '\b(429|502|503|504)\b')

        if ($isTransient -and $attempt -lt $MaxRetries) {
            $delay = [Math]::Min(60, 5 * $attempt)
            Write-Host "  Transient network error downloading $Repo. Retry $attempt/$MaxRetries in ${delay}s..."
            Start-Sleep -Seconds $delay
            continue
        }

        break
    }

    if ($exitCode -ne 0) {
        if ($isGated) {
            Write-Host "  ERROR: This model repo appears to be gated/restricted: $Repo"
            Write-Host "  Fix: 1) Visit https://huggingface.co/$Repo and request access (if required)."
            Write-Host "       2) Create a token: https://huggingface.co/settings/tokens"
            Write-Host "       3) Login: huggingface-cli login"
            Write-Host "          (or set env var HUGGINGFACE_HUB_TOKEN / HF_TOKEN and retry)"
        } else {
            Write-Host "  ERROR: Download failed: $Repo (exit $exitCode)"
        }

        if ($text -match 'Consistency check failed') {
            Write-Host "  Hint: 这通常是下载不完整导致。可尝试："
            Write-Host "    1) 重新运行脚本（本脚本会自动 --force-download 重试一次）"
            Write-Host "    2) 设 HF_MAX_WORKERS=1 降低并发：例如在 PowerShell 里执行: $env:HF_MAX_WORKERS='1'"
            Write-Host "    3) 若使用镜像(HF_ENDPOINT)，可暂时去掉镜像重试"
            Write-Host "    4) 或设 HF_FORCE_DOWNLOAD=1 强制全程 --force-download"
        }

        # Print last few lines for context without flooding the terminal
        $tail = ($text -split "`r?`n")
        if ($tail.Length -gt 0) {
            Write-Host "  --- output (tail) ---"
            ($tail | Select-Object -Last 20) | ForEach-Object { Write-Host "  $_" }
            Write-Host "  ---------------------"
        }

        if ($Optional -or ($isGated -and $script:skipGated)) {
            if ($isGated -and $script:skipGated) {
                Write-Host "  Gated model skipped (HF_SKIP_GATED=0 to force fail): $Repo"
            }
            Write-Host "  Optional download failed, skipped: $Repo"
            return
        }

        throw "Download failed: $Repo"
    }
}

$maxRetries = if ($env:HF_MAX_RETRIES) { [int]$env:HF_MAX_RETRIES } else { 3 }
$maxWorkers = if ($env:HF_MAX_WORKERS) { [int]$env:HF_MAX_WORKERS } else { 2 }

$profile = if ($env:RL_MODEL_PROFILE -and $env:RL_MODEL_PROFILE.Trim()) {
    $env:RL_MODEL_PROFILE.Trim().ToLowerInvariant()
} else {
    'runtime'
}

if ($profile -notin @('runtime', 'full')) {
    throw "Invalid RL_MODEL_PROFILE: $profile (expected runtime/full)"
}

$qwenRepo = if ($env:QWEN2VL_REPO -and $env:QWEN2VL_REPO.Trim()) {
    $env:QWEN2VL_REPO.Trim()
} else {
    'Qwen/Qwen2-VL-2B-Instruct'
}

$depthV3Repo = if ($env:DEPTH_V3_REPO -and $env:DEPTH_V3_REPO.Trim()) {
    $env:DEPTH_V3_REPO.Trim()
} else {
    ''
}

Write-Host ""
Write-Host "Starting downloads (profile=$profile)..."
Write-Host "Model dir: $modelDir"
Write-Host ""

Write-Host "[1/2] Models used by implemented server endpoints"
Write-Host "  BiRefNet (background removal)"
Invoke-HFDownload -Repo 'ZhengPeng7/BiRefNet' -LocalDir (Join-Path $modelDir 'birefnet') -MaxRetries $maxRetries -MaxWorkers $maxWorkers

Write-Host "  Qwen2-VL (VLM analyze endpoint)"
Invoke-HFDownload -Repo $qwenRepo -LocalDir (Join-Path $modelDir 'qwen2-vl-2b') -MaxRetries $maxRetries -MaxWorkers $maxWorkers

if ($profile -eq 'full') {
    Write-Host ""
    Write-Host "[2/2] Planned models (one per module)"

    Write-Host "  Depth Anything V3 (depth estimation)"
    $da3Dir = Join-Path $modelDir 'depth-anything-v3'
    New-Item -ItemType Directory -Path $da3Dir -Force | Out-Null
    if (-not (Test-Path (Join-Path $da3Dir '.placeholder'))) {
        Set-Content -Path (Join-Path $da3Dir '.placeholder') -Value 'placeholder' -Encoding ascii
    }
    if ($depthV3Repo) {
        Write-Host "  Trying Hugging Face repo for DA3: $depthV3Repo"
        Invoke-HFDownload -Repo $depthV3Repo -LocalDir $da3Dir -Optional -MaxRetries $maxRetries -MaxWorkers $maxWorkers
    } else {
        Write-Host "  DA3 权重未配置 Hugging Face repo_id，已创建占位目录: depth-anything-v3"
        Write-Host "  如需自动下载，请设置环境变量 DEPTH_V3_REPO 为可用的 HF repo_id 后重跑。"
    }

    Write-Host "  Zero123++ v1.2 (multi-view generation; router currently placeholder)"
    Invoke-HFDownload -Repo 'sudo-ai/zero123plus-v1.2' -LocalDir (Join-Path $modelDir 'zero123plus-v1.2') -MaxRetries $maxRetries -MaxWorkers $maxWorkers

    Write-Host "  AutoGLM-Phone-9B (agent planned; integration in code is TODO)"
    Invoke-HFDownload -Repo 'zai-org/AutoGLM-Phone-9B' -LocalDir (Join-Path $modelDir 'autoglm-phone-9b') -MaxRetries $maxRetries -MaxWorkers $maxWorkers

    # LGM 目前在代码里是占位，且通常不以 HuggingFace 标准 from_pretrained 形式提供。
    # 这里创建目录占位，方便你后续手动放权重/克隆仓库。
    $lgmDir = Join-Path $modelDir 'lgm'
    New-Item -ItemType Directory -Path $lgmDir -Force | Out-Null
    if (-not (Test-Path (Join-Path $lgmDir '.placeholder'))) {
        Set-Content -Path (Join-Path $lgmDir '.placeholder') -Value 'placeholder' -Encoding ascii
    }
    Write-Host "  Created placeholder dir: lgm"
}

Write-Host ""
Write-Host "=========================================="
Write-Host "Done."
Write-Host "Model dir: $modelDir"
Get-ChildItem -Path $modelDir | Format-Table Name,Mode,Length,LastWriteTime
Write-Host "=========================================="
