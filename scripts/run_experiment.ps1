# Chay mot kich ban thuc nghiem cu the (Windows / PowerShell).
#
# Cach dung:
#   .\scripts\run_experiment.ps1 exp-correctness
#   .\scripts\run_experiment.ps1 exp-stream-runtime
#   .\scripts\run_experiment.ps1 exp-window-memory
#   .\scripts\run_experiment.ps1 exp-batch-tuning
#   .\scripts\run_experiment.ps1 exp-regularity

param(
    [Parameter(Mandatory = $true)]
    [ValidateSet('exp-correctness', 'exp-stream-runtime', 'exp-window-memory', 'exp-batch-tuning', 'exp-regularity')]
    [string]$Experiment
)

$ErrorActionPreference = 'Stop'
Set-Location -Path (Resolve-Path "$PSScriptRoot\..")

$jar = "target\huflit-mos-spm.jar"
if (-not (Test-Path $jar)) {
    & "$PSScriptRoot\build.ps1"
}

java -Xmx4g -jar $jar $Experiment
