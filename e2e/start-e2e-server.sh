#!/usr/bin/env bash
set -euo pipefail

# Starts AulaReserv with the real production Angular PWA build (`prod,e2e` profiles)
# connected strictly to the isolated E2E PostgreSQL database (never production DB).

CURRENT_JAVA_VER="$("${JAVA_HOME:+${JAVA_HOME}/bin/}java" -version 2>&1 | head -n 1 || true)"
if [[ "${CURRENT_JAVA_VER}" != *"\"21."* ]] && [[ "${CURRENT_JAVA_VER}" != *"\"17."* ]]; then
  if [[ -d "${HOME}/.sdkman/candidates/java/21.0.4-tem" ]]; then
    export JAVA_HOME="${HOME}/.sdkman/candidates/java/21.0.4-tem"
    export PATH="${JAVA_HOME}/bin:${PATH}"
  fi
fi

export E2E_POSTGRES_PORT="${E2E_POSTGRES_PORT:-5434}"
export E2E_POSTGRES_DB="${E2E_POSTGRES_DB:-aulaReserv_e2e}"
export E2E_POSTGRES_USER="${E2E_POSTGRES_USER:-aulareserv_e2e}"
export E2E_POSTGRES_PASSWORD="${E2E_POSTGRES_PASSWORD:-e2e_ephemeral_local_pw}"
export E2E_SERVER_PORT="${E2E_SERVER_PORT:-8081}"
export E2E_DATASOURCE_URL="${E2E_DATASOURCE_URL:-jdbc:postgresql://127.0.0.1:${E2E_POSTGRES_PORT}/${E2E_POSTGRES_DB}}"
export E2E_DATASOURCE_USERNAME="${E2E_DATASOURCE_USERNAME:-${E2E_POSTGRES_USER}}"
export E2E_DATASOURCE_PASSWORD="${E2E_DATASOURCE_PASSWORD:-${E2E_POSTGRES_PASSWORD}}"

if [[ -z "${JHIPSTER_SECURITY_AUTHENTICATION_JWT_BASE64_SECRET:-}" ]]; then
  export JHIPSTER_SECURITY_AUTHENTICATION_JWT_BASE64_SECRET
  JHIPSTER_SECURITY_AUTHENTICATION_JWT_BASE64_SECRET="$(openssl rand -base64 64 | tr -d '\n')"
fi

export SPRING_PROFILES_ACTIVE="prod,e2e"

if [[ -n "${E2E_JAR_PATH:-}" ]] && [[ -f "${E2E_JAR_PATH}" ]]; then
  exec "${JAVA_HOME:+${JAVA_HOME}/bin/}java" -Xmx512m -jar "${E2E_JAR_PATH}"
fi

if [[ ! -f "target/classes/static/ngsw-worker.js" ]]; then
  echo "[e2e] Production Angular PWA build not found in target/classes/static/. Building with npm run webapp:prod..."
  npm run webapp:prod
fi

exec ./mvnw -ntp spring-boot:run -Pprod -Dmaven.gitcommitid.skip=true -Dskip.installnodenpm -Dskip.npm --batch-mode
