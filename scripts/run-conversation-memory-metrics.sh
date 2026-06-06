#!/usr/bin/env bash
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
PROJECT_ROOT="$(cd "${SCRIPT_DIR}/.." && pwd)"

DATASET="${MEMORY_METRICS_DATASET:-classpath:conversation-memory-15turn-cases.jsonl}"
REPORT_PATH="${MEMORY_METRICS_REPORT_PATH:-${PROJECT_ROOT}/bootstrap/output/conversation-memory-metrics-report.json}"

if [[ "${REPORT_PATH}" != /* ]]; then
  REPORT_PATH="${PROJECT_ROOT}/${REPORT_PATH}"
fi

resolve_dataset_file() {
  local location="$1"
  if [[ "${location}" == classpath:* ]]; then
    echo "${PROJECT_ROOT}/bootstrap/src/test/resources/${location#classpath:}"
  elif [[ "${location}" == /* ]]; then
    echo "${location}"
  else
    echo "${PROJECT_ROOT}/${location}"
  fi
}

find_maven() {
  if [[ -n "${MVN:-}" ]]; then
    echo "${MVN}"
  elif [[ -x "/Users/hjan/Java/maven/apache-maven-3.9.9/bin/mvn" ]]; then
    echo "/Users/hjan/Java/maven/apache-maven-3.9.9/bin/mvn"
  elif command -v mvn >/dev/null 2>&1; then
    command -v mvn
  else
    echo ""
  fi
}

cd "${PROJECT_ROOT}"

DATASET_FILE="$(resolve_dataset_file "${DATASET}")"
MAVEN_BIN="$(find_maven)"

if [[ -z "${MAVEN_BIN}" || ! -x "${MAVEN_BIN}" ]]; then
  echo "[memory-metrics] Maven executable not found. Set MVN=/path/to/mvn." >&2
  exit 2
fi

if [[ ! -f "${DATASET_FILE}" ]]; then
  echo "[memory-metrics] Dataset file not found: ${DATASET_FILE}" >&2
  exit 2
fi

mkdir -p "$(dirname "${REPORT_PATH}")" "${PROJECT_ROOT}/output/backups"

MAVEN_ARGS=(
  -pl bootstrap
  -am
  -Dtest=ConversationMemoryQualityMetricsTests
  -Dsurefire.failIfNoSpecifiedTests=false
  "-Dmemory.metrics.dataset=${DATASET}"
  "-Dmemory.metrics.report.path=${REPORT_PATH}"
)

if [[ -n "${MEMORY_MIN_TOKEN_SAVING_RATE:-}" ]]; then
  MAVEN_ARGS+=("-Dmemory.metrics.min.token.saving.rate=${MEMORY_MIN_TOKEN_SAVING_RATE}")
fi
if [[ -n "${MEMORY_MIN_ACCURACY_RETENTION_RATE:-}" ]]; then
  MAVEN_ARGS+=("-Dmemory.metrics.min.answer.accuracy.retention.rate=${MEMORY_MIN_ACCURACY_RETENTION_RATE}")
fi

echo "[memory-metrics] Project: ${PROJECT_ROOT}"
echo "[memory-metrics] Dataset: ${DATASET} (${DATASET_FILE})"
echo "[memory-metrics] Report: ${REPORT_PATH}"
echo "[memory-metrics] Maven: ${MAVEN_BIN}"
echo "[memory-metrics] Running conversation memory metrics..."

START_SECONDS="$(date +%s)"
"${MAVEN_BIN}" "${MAVEN_ARGS[@]}" test
END_SECONDS="$(date +%s)"

echo "[memory-metrics] Maven finished in $((END_SECONDS - START_SECONDS))s"

if [[ ! -f "${REPORT_PATH}" ]]; then
  echo "[memory-metrics] Report was not generated: ${REPORT_PATH}" >&2
  exit 1
fi

if command -v node >/dev/null 2>&1; then
  node - "${REPORT_PATH}" <<'NODE'
const fs = require("fs");
const reportPath = process.argv[2];
const report = JSON.parse(fs.readFileSync(reportPath, "utf8"));
const summary = report.summary || {};
const cases = report.cases || [];
const pct = (value) => `${(value * 100).toFixed(2)}%`;
const min = (values) => values.length === 0 ? 0 : Math.min(...values);
const max = (values) => values.length === 0 ? 0 : Math.max(...values);

const savingRates = cases.map((item) => item.tokenSavingRate).filter(Number.isFinite);
const retentionRates = cases.map((item) => item.answerAccuracyRetentionRate).filter(Number.isFinite);

console.log("");
console.log("===== Conversation Memory Summary =====");
console.log(`Report: ${reportPath}`);
console.log(`Total cases: ${summary.totalCases ?? cases.length}`);
console.log(`Average token saving rate: ${pct(summary.averageTokenSavingRate ?? 0)}`);
console.log(`Average answer accuracy retention rate: ${pct(summary.averageAnswerAccuracyRetentionRate ?? 0)}`);
console.log(`Average compressed fact coverage: ${pct(summary.averageCompressedFactCoverage ?? 0)}`);
console.log(`Total full tokens: ${summary.totalFullTokens ?? 0}`);
console.log(`Total compressed tokens: ${summary.totalCompressedTokens ?? 0}`);
if (savingRates.length > 0) {
  console.log(`Token saving rate range: min=${pct(min(savingRates))}, max=${pct(max(savingRates))}`);
}
if (retentionRates.length > 0) {
  console.log(`Accuracy retention range: min=${pct(min(retentionRates))}, max=${pct(max(retentionRates))}`);
}
console.log("=======================================");
NODE
else
  echo "[memory-metrics] node not found; skip JSON summary. Report: ${REPORT_PATH}"
fi
