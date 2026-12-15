#!/usr/bin/env bash
# Idempotent topic creation: 4 topics + 4 matching .DLT, 6 partitions, replication 1.
set -euo pipefail

BOOTSTRAP="${KAFKA_BOOTSTRAP_SERVERS:-kafka:9092}"
PARTITIONS="${TOPIC_PARTITIONS:-6}"
REPLICATION="${TOPIC_REPLICATION:-1}"
MAX_TRIES="${KAFKA_WAIT_TRIES:-30}"
TOPICS=(loan-applications scoring-results approval-decisions disbursements)

BIN="${KAFKA_BIN:-/opt/kafka/bin}"
if [ -x "$BIN/kafka-topics.sh" ]; then KT="$BIN/kafka-topics.sh"; else KT="$(command -v kafka-topics)"; fi

i=0
until "$KT" --bootstrap-server "$BOOTSTRAP" --list >/dev/null 2>&1; do
  i=$((i + 1))
  if [ "$i" -ge "$MAX_TRIES" ]; then
    echo "create-topics: broker $BOOTSTRAP not reachable after $MAX_TRIES tries" >&2
    exit 1
  fi
  sleep 2
done

for t in "${TOPICS[@]}"; do
  for name in "$t" "$t.DLT"; do
    "$KT" --bootstrap-server "$BOOTSTRAP" --create --if-not-exists \
      --topic "$name" --partitions "$PARTITIONS" --replication-factor "$REPLICATION"
  done
done
"$KT" --bootstrap-server "$BOOTSTRAP" --list
