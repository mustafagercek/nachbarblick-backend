#!/usr/bin/env bash
# Shows for each refining step what it adds, how often it agrees with the source where that knows the type of a school, and warns
# if it makes something worse. scripts/refine.sh checks the same, but saves the result and shows no examples.
# Tries out the steps on the current data and changes nothing. Useful before and after adding or changing a step.
#
#   scripts/check-steps.sh                         everything
#   scripts/check-steps.sh schools 08136           only some places, like scripts/refine.sh
#   scripts/check-steps.sh schools.school_types    only the methods for this column, takes a few seconds
set -euo pipefail
cd "$(dirname "$0")/.."

echo "Building and starting ..."
./gradlew --quiet --console=plain :app:bootRun --args="check-steps $*"
