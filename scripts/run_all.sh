#!/usr/bin/env bash
# Chay tuan tu 5 kich ban thuc nghiem (macOS / Linux).
# Tu dong bien dich neu file JAR chua co.
#
# Cach dung: tu thu muc goc du an, chay:
#   ./scripts/run_all.sh

set -e
cd "$(dirname "$0")/.."

JAR="target/huflit-mos-spm.jar"

if [ ! -f "$JAR" ]; then
    echo "Khong tim thay JAR. Goi build truoc..."
    bash "$(dirname "$0")/build.sh"
fi

echo "Bat dau chay toan bo thuc nghiem. Ket qua se nam trong thu muc results/."
java -Xmx4g -jar "$JAR" exp-all
