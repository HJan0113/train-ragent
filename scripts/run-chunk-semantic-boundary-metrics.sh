#!/usr/bin/env bash
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
PROJECT_ROOT="$(cd "${SCRIPT_DIR}/.." && pwd)"

DATASET="${CHUNK_METRICS_DATASET:-classpath:chunk-semantic-boundary-cases.jsonl}"
REPORT_PATH="${CHUNK_METRICS_REPORT_PATH:-${PROJECT_ROOT}/bootstrap/output/chunk-semantic-boundary-report.json}"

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
  echo "[chunk-metrics] Maven executable not found. Set MVN=/path/to/mvn." >&2
  exit 2
fi

if [[ ! -f "${DATASET_FILE}" ]]; then
  echo "[chunk-metrics] Dataset file not found: ${DATASET_FILE}" >&2
  exit 2
fi

mkdir -p "$(dirname "${REPORT_PATH}")" "${PROJECT_ROOT}/output/backups"

MAVEN_ARGS=(
  -pl bootstrap
  -am
  -Dtest=ChunkSemanticBoundaryMetricsTests
  -Dsurefire.failIfNoSpecifiedTests=false
  "-Dchunk.metrics.dataset=${DATASET}"
  "-Dchunk.metrics.report.path=${REPORT_PATH}"
)

if [[ -n "${CHUNK_MAX_SEMANTIC_TRUNCATION_RATE:-}" ]]; then
  MAVEN_ARGS+=("-Dchunk.metrics.max.semantic.truncation.rate=${CHUNK_MAX_SEMANTIC_TRUNCATION_RATE}")
fi

echo "[chunk-metrics] Project: ${PROJECT_ROOT}"
echo "[chunk-metrics] Dataset: ${DATASET} (${DATASET_FILE})"
echo "[chunk-metrics] Report: ${REPORT_PATH}"
echo "[chunk-metrics] Maven: ${MAVEN_BIN}"
echo "[chunk-metrics] Running chunk semantic boundary metrics..."

START_SECONDS="$(date +%s)"
"${MAVEN_BIN}" "${MAVEN_ARGS[@]}" test
END_SECONDS="$(date +%s)"

echo "[chunk-metrics] Maven finished in $((END_SECONDS - START_SECONDS))s"

if [[ ! -f "${REPORT_PATH}" ]]; then
  echo "[chunk-metrics] Report was not generated: ${REPORT_PATH}" >&2
  exit 1
fi

if command -v node >/dev/null 2>&1; then
  node - "${REPORT_PATH}" <<'NODE'
const fs = require("fs");
const reportPath = process.argv[2];
const report = JSON.parse(fs.readFileSync(reportPath, "utf8"));
const summary = report.summary || {};
const byStrategy = summary.byStrategy || {};
const pct = (value) => `${(value * 100).toFixed(2)}%`;

console.log("");
console.log("===== Chunk Semantic Boundary Summary =====");
console.log(`Report: ${reportPath}`);
console.log(`Total cases: ${summary.totalCases ?? 0}`);
console.log(`Protected units: ${summary.protectedUnits ?? 0}`);
console.log(`Evaluated units: ${summary.evaluatedUnits ?? 0}`);
console.log(`Cut units: ${summary.cutUnits ?? 0}`);
console.log(`Semantic truncation rate: ${pct(summary.semanticTruncationRate ?? 0)}`);
for (const [strategy, item] of Object.entries(byStrategy)) {
  console.log(`${strategy}: cases=${item.caseCount ?? 0}, cut=${item.cutUnits ?? 0}/${item.evaluatedUnits ?? 0}, rate=${pct(item.semanticTruncationRate ?? 0)}`);
}
console.log("===========================================");
NODE
else
  echo "[chunk-metrics] node not found; skip JSON summary. Report: ${REPORT_PATH}"
fi
