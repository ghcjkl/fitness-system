# 把本地 AI 服务源码同步到本仓库 ai/ 目录，避免两份代码手工复制后漂移。
# 用法（在仓库任意位置执行）：
#   powershell -ExecutionPolicy Bypass -File scripts\sync-ai.ps1
#   powershell -ExecutionPolicy Bypass -File scripts\sync-ai.ps1 -Source "D:\my\FitnessAI"
# 只同步代码与依赖清单，不同步 .env、data/、models/ 等本地资源。

[CmdletBinding()]
param(
    # 本地开发用的 AI 源码根目录
    [string]$Source = 'E:\pycham2019\FitnessAI',
    # 仓库内的 ai 目录，留空则取脚本上一级目录下的 ai
    [string]$Target
)

$ErrorActionPreference = 'Stop'

# 兼容部分老版本 PowerShell 取不到 $PSScriptRoot 的情况
$scriptDir = $PSScriptRoot
if (-not $scriptDir) {
    $scriptDir = Split-Path -Parent $MyInvocation.MyCommand.Definition
}
if (-not $Target) {
    $Target = Join-Path (Split-Path -Parent $scriptDir) 'ai'
}

if (-not (Test-Path (Join-Path $Source 'app'))) {
    Write-Host "源目录不存在或缺少 app 子目录：$Source" -ForegroundColor Red
    exit 1
}

if (-not (Test-Path $Target)) {
    New-Item -ItemType Directory -Path $Target | Out-Null
}

Write-Host "同步 $Source\app -> $Target\app" -ForegroundColor Cyan
# /MIR 镜像同步：源里删掉的文件在目标里也会删除；排除缓存目录
robocopy (Join-Path $Source 'app') (Join-Path $Target 'app') /MIR /XD __pycache__ /NFL /NDL /NJH /NJS /NP
# robocopy 退出码 0~7 表示成功（1=有复制，2=有额外文件被删，3=两者都有）
if ($LASTEXITCODE -ge 8) {
    Write-Host "robocopy 同步 app 失败，退出码 $LASTEXITCODE" -ForegroundColor Red
    exit $LASTEXITCODE
}

# 验收用例一并同步，保证仓库里的测试和代码同源
$tests = Join-Path $Source 'tests'
if (Test-Path $tests) {
    Write-Host "同步 $tests -> $Target\tests" -ForegroundColor Cyan
    robocopy $tests (Join-Path $Target 'tests') /MIR /XD __pycache__ /NFL /NDL /NJH /NJS /NP
    if ($LASTEXITCODE -ge 8) {
        Write-Host "robocopy 同步 tests 失败，退出码 $LASTEXITCODE" -ForegroundColor Red
        exit $LASTEXITCODE
    }
}

$requirements = Join-Path $Source 'requirements.txt'
if (Test-Path $requirements) {
    Copy-Item $requirements (Join-Path $Target 'requirements.txt') -Force
    Write-Host "已更新 requirements.txt" -ForegroundColor Green
} else {
    Write-Host "源目录未找到 requirements.txt，跳过" -ForegroundColor Yellow
}

Write-Host "同步完成，请检查 git status 后提交" -ForegroundColor Green
