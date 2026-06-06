#!/usr/bin/env bash
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
PROJECT_ROOT="$(cd "${SCRIPT_DIR}/.." && pwd)"
LOCAL_ENV="${RAG_METRICS_ENV_FILE:-${PROJECT_ROOT}/output/rag-quality.env}"

if [[ -f "${LOCAL_ENV}" ]]; then
  # shellcheck disable=SC1090
  source "${LOCAL_ENV}"
fi

DATASET="${RAG_METRICS_DATASET:-classpath:rag-quality-cases.jsonl}"
REPORT_PATH="${RAG_METRICS_REPORT_PATH:-${PROJECT_ROOT}/bootstrap/output/rag-quality-metrics-report.json}"
BACKUP_DIR="${RAG_METRICS_BACKUP_DIR:-${PROJECT_ROOT}/output/backups}"
RAG_UNIQUE_NAME="${RAG_UNIQUE_NAME:-${UNIQUE_NAME:--HJan}}"
SPRING_DATA_REDIS_PASSWORD="${SPRING_DATA_REDIS_PASSWORD:-${REDIS_PASSWORD:-}}"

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

require_env() {
  local name="$1"
  if [[ -z "${!name:-}" ]]; then
    echo "[rag-quality] Missing required env: ${name}" >&2
    echo "[rag-quality] Set it in ${LOCAL_ENV} or export it before running." >&2
    exit 2
  fi
}

format_status() {
  local name="$1"
  if [[ -n "${!name:-}" ]]; then
    echo "set"
  else
    echo "missing"
  fi
}

cd "${PROJECT_ROOT}"

DATASET_FILE="$(resolve_dataset_file "${DATASET}")"
MAVEN_BIN="$(find_maven)"

if [[ -z "${MAVEN_BIN}" || ! -x "${MAVEN_BIN}" ]]; then
  echo "[rag-quality] Maven executable not found. Set MVN=/path/to/mvn." >&2
  exit 2
fi

if [[ ! -f "${DATASET_FILE}" ]]; then
  echo "[rag-quality] Dataset file not found: ${DATASET_FILE}" >&2
  exit 2
fi

require_env "BAILIAN_API_KEY"
require_env "SILICONFLOW_API_KEY"
require_env "SPRING_DATA_REDIS_PASSWORD"
require_env "SPRING_DATASOURCE_PASSWORD"
require_env "RUSTFS_SECRET_ACCESS_KEY"
export BAILIAN_API_KEY SILICONFLOW_API_KEY
export SPRING_DATA_REDIS_PASSWORD SPRING_DATASOURCE_PASSWORD RUSTFS_SECRET_ACCESS_KEY

mkdir -p "$(dirname "${REPORT_PATH}")" "${BACKUP_DIR}"
if [[ -f "${REPORT_PATH}" ]]; then
  TS="$(date +%Y%m%d-%H%M%S)"
  BACKUP_PATH="${BACKUP_DIR}/rag-quality-metrics-report-before-${TS}.json"
  cp "${REPORT_PATH}" "${BACKUP_PATH}"
  echo "[rag-quality] Backed up previous report: ${BACKUP_PATH}"
fi

MAVEN_ARGS=(
  -pl bootstrap
  -am
  -Dtest=RagQualityMetricsTests
  -Dsurefire.failIfNoSpecifiedTests=false
  -Drag.metrics.enabled=true
  "-Drag.metrics.dataset=${DATASET}"
  "-Drag.metrics.report.path=${REPORT_PATH}"
  "-Dunique-name=${RAG_UNIQUE_NAME}"
)

if [[ -n "${RAG_MIN_INTENT_TOP1:-}" ]]; then
  MAVEN_ARGS+=("-Drag.metrics.min.intent.top1=${RAG_MIN_INTENT_TOP1}")
fi
if [[ -n "${RAG_MIN_RECALL_AT_1:-}" ]]; then
  MAVEN_ARGS+=("-Drag.metrics.min.recall.at.1=${RAG_MIN_RECALL_AT_1}")
fi
if [[ -n "${RAG_MIN_RECALL_AT_3:-}" ]]; then
  MAVEN_ARGS+=("-Drag.metrics.min.recall.at.3=${RAG_MIN_RECALL_AT_3}")
fi
if [[ -n "${RAG_MIN_RECALL_AT_5:-}" ]]; then
  MAVEN_ARGS+=("-Drag.metrics.min.recall.at.5=${RAG_MIN_RECALL_AT_5}")
fi
if [[ -n "${RAG_MIN_RECALL_AT_10:-}" ]]; then
  MAVEN_ARGS+=("-Drag.metrics.min.recall.at.10=${RAG_MIN_RECALL_AT_10}")
fi

echo "[rag-quality] Project: ${PROJECT_ROOT}"
echo "[rag-quality] Dataset: ${DATASET} (${DATASET_FILE})"
echo "[rag-quality] Report: ${REPORT_PATH}"
echo "[rag-quality] Maven: ${MAVEN_BIN}"
echo "[rag-quality] unique-name: ${RAG_UNIQUE_NAME}"
echo "[rag-quality] BAILIAN_API_KEY: $(format_status BAILIAN_API_KEY)"
echo "[rag-quality] SILICONFLOW_API_KEY: $(format_status SILICONFLOW_API_KEY)"
echo "[rag-quality] Running unit-test based RAG quality check..."

START_SECONDS="$(date +%s)"
"${MAVEN_BIN}" "${MAVEN_ARGS[@]}" test
END_SECONDS="$(date +%s)"

echo "[rag-quality] Maven finished in $((END_SECONDS - START_SECONDS))s"

if [[ ! -f "${REPORT_PATH}" ]]; then
  echo "[rag-quality] Report was not generated: ${REPORT_PATH}" >&2
  exit 1
fi

if command -v node >/dev/null 2>&1; then
  node - "${REPORT_PATH}" <<'NODE'
const fs = require("fs");
const reportPath = process.argv[2];
const report = JSON.parse(fs.readFileSync(reportPath, "utf8"));
const cases = report.cases || [];
const summary = report.summary || {};
const ks = [1, 3, 5, 10];

const avg = (values) => values.length === 0 ? 0 : values.reduce((sum, value) => sum + value, 0) / values.length;
const pct = (value) => `${(value * 100).toFixed(2)}%`;
const quantile = (values, q) => {
  if (values.length === 0) return 0;
  const sorted = [...values].sort((a, b) => a - b);
  const pos = (sorted.length - 1) * q;
  const lo = Math.floor(pos);
  const hi = Math.ceil(pos);
  return sorted[lo] + (sorted[hi] - sorted[lo]) * (pos - lo);
};

const hitAtK = Object.fromEntries(ks.map((k) => {
  const hit = avg(cases.map((item) => {
    const refs = new Set(item.referenceDocIds || []);
    return (item.retrievedDocIds || []).slice(0, k).some((docId) => refs.has(docId)) ? 1 : 0;
  }));
  return [k, hit];
}));

const mrrAt10 = avg(cases.map((item) => {
  const refs = new Set(item.referenceDocIds || []);
  const rank = (item.retrievedDocIds || []).slice(0, 10).findIndex((docId) => refs.has(docId));
  return rank >= 0 ? 1 / (rank + 1) : 0;
}));

const latencies = cases.map((item) => item.latencyMs).filter(Number.isFinite);

console.log("");
console.log("===== RAG Quality Summary =====");
console.log(`Report: ${reportPath}`);
console.log(`Total cases: ${summary.totalCases ?? cases.length}`);
console.log(`Intent Top-1: ${summary.intentTop1Correct ?? 0}/${summary.intentCases ?? 0} = ${pct(summary.intentTop1Accuracy ?? 0)}`);
for (const k of ks) {
  console.log(`Recall@${k}: ${pct((summary.recallAtK || {})[String(k)] ?? 0)}`);
}
for (const k of ks) {
  console.log(`Hit@${k}: ${pct(hitAtK[k])}`);
}
console.log(`MRR@10: ${mrrAt10.toFixed(4)}`);
if (latencies.length > 0) {
  console.log(`Latency: avg=${Math.round(avg(latencies))}ms, p50=${Math.round(quantile(latencies, 0.5))}ms, p95=${Math.round(quantile(latencies, 0.95))}ms, max=${Math.max(...latencies)}ms`);
}
console.log("===============================");
NODE
else
  echo "[rag-quality] node not found; skip JSON summary. Report: ${REPORT_PATH}"
fi
