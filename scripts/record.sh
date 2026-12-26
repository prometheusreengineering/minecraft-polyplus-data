#!/usr/bin/env bash
# Records recording.jsonl with the account Verity has (verity account login) and cuts it down to published.jsonl.
# Needs mvn package, and VERITY_CLI, the path of Verity's CLI jar.
set -euo pipefail
cd "$(dirname "$0")/.."

java -jar target/polyplus-replay.jar record &
recorder=$!
trap 'kill $recorder 2>/dev/null || true' EXIT
java -jar "$VERITY_CLI" run verity-record.json -r record-report
kill $recorder
wait $recorder || true
java -jar target/polyplus-replay.jar sanitize
