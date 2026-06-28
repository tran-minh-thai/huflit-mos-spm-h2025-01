#!/usr/bin/env bash
# Bien dich du an bang Maven (macOS / Linux).
# Yeu cau: Maven 3.6+ va JDK 11+.
#
# Cach dung: tu thu muc goc du an, chay:
#   ./scripts/build.sh

set -e
cd "$(dirname "$0")/.."

echo "Bien dich huflit-mos-spm bang Maven..."
mvn -q clean package

echo "Hoan tat. File JAR nam o: target/huflit-mos-spm.jar"
