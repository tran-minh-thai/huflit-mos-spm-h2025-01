# Bien dich du an bang Maven (Windows / PowerShell).
# Yeu cau: Maven 3.6+ va JDK 11+.
#
# Cach dung: tu thu muc goc du an, chay:
#   .\scripts\build.ps1

$ErrorActionPreference = 'Stop'
Set-Location -Path (Resolve-Path "$PSScriptRoot\..")

Write-Host "Bien dich huflit-mos-spm bang Maven..." -ForegroundColor Cyan
mvn -q clean package

if ($LASTEXITCODE -ne 0) {
    Write-Host "Build that bai." -ForegroundColor Red
    exit $LASTEXITCODE
}

Write-Host "Hoan tat. File JAR nam o: target/huflit-mos-spm.jar" -ForegroundColor Green
