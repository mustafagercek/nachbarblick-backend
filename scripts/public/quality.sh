#!/usr/bin/env bash
# Shows for each table how many rows have their important fields filled. Filled does not mean correct.
# Changes nothing. After each import and scripts/public/refine.sh the changes are added to data/quality-history.csv.
#
#   scripts/public/quality.sh                  everything
#   scripts/public/quality.sh | grep schools   only schools
set -euo pipefail
cd "$(dirname "$0")/../.."

./gradlew --quiet --console=plain :app:bootRun --args="quality"
