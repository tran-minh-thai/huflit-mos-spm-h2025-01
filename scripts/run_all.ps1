# Chay tuan tu 5 kich ban thuc nghiem (Windows / PowerShell).
# Tu dong bien dich neu file JAR chua co.
#
# Cach dung: tu thu muc goc du an, chay:
#   .\scripts\run_all.ps1

$ErrorActionPreference = 'Stop'
Set-Location -Path (Resolve-Path "$PSScriptRoot\..")

$jar = "target\huflit-mos-spm.jar"

if (-not (Test-Path $jar)) {
    Write-Host "Khong tim thay JAR. Goi build truoc..." -ForegroundColor Yellow
    & "$PSScriptRoot\build.ps1"
}

Write-Host "Bat dau chay toan bo thuc nghiem. Ket qua se nam trong thu muc results\." -ForegroundColor Cyan
java -Xmx4g -jar $jar exp-all
