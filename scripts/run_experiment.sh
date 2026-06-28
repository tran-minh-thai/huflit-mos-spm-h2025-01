#!/usr/bin/env bash
# Chay mot kich ban thuc nghiem cu the (macOS / Linux).
#
# Cach dung:
#   ./scripts/run_experiment.sh exp-correctness
#   ./scripts/run_experiment.sh exp-stream-runtime
#   ./scripts/run_experiment.sh exp-window-memory
#   ./scripts/run_experiment.sh exp-batch-tuning
#   ./scripts/run_experiment.sh exp-regularity

set -e
cd "$(dirname "$0")/.."

EXP="${1:-}"
case "$EXP" in
    exp-correctness|exp-stream-runtime|exp-window-memory|exp-batch-tuning|exp-regularity) ;;
    *)
        echo "Tham so khong hop le. Cach dung: $0 <exp-correctness|exp-stream-runtime|exp-window-memory|exp-batch-tuning|exp-regularity>"
        exit 1
        ;;
esac

JAR="target/huflit-mos-spm.jar"
if [ ! -f "$JAR" ]; then
    bash "$(dirname "$0")/build.sh"
fi

java -Xmx4g -jar "$JAR" "$EXP"
