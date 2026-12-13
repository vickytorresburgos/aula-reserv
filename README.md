# AulaReserv

Aplicación monolítica **JHipster (Angular PWA + Spring Boot + PostgreSQL + Liquibase + JWT)** para la gestión y reserva de espacios universitarios, desarrollada bajo principios de **Seguridad**, **Twelve-Factor App**, **Testing automatizado (JUnit 5, Testcontainers, Jest, Playwright)**, **Observabilidad ELK** e **Integración Continua con GitHub Actions**.

---

## Documentación del Proyecto

- [AGENTS.md](AGENTS.md) — Contexto, arquitectura, reglas de trabajo y _Definition of Done_.
- [docs/REQUIREMENTS.md](docs/REQUIREMENTS.md) — Requerimientos funcionales, no funcionales, casos de uso, matriz de permisos y criterios de aceptación.
- [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md) — Arquitectura por capas, modelo ER, concurrencia, PWA, ELK y contratos REST implementados.
- [docs/BUSINESS_RULES.md](docs/BUSINESS_RULES.md) — Reglas de negocio (`RN-01` a `RN-22`) y casos borde.
- [docs/SECURITY.md](docs/SECURITY.md) — Controles OWASP, autenticación JWT, RBAC/ownership, STRIDE y evidencia en código.
- [docs/TWELVE_FACTORS.md](docs/TWELVE_FACTORS.md) — Cumplimiento verificado de los 12 factores.
- [docs/TEST_PLAN.md](docs/TEST_PLAN.md) — Pirámide de pruebas (JUnit 5, Testcontainers, Jest, Playwright, CI).
- [docs/OBSERVABILITY_ELK.md](docs/OBSERVABILITY_ELK.md) — Logging JSON estructurado, despliegue independiente de ELK y troubleshooting.
- [docs/IMPLEMENTATION_PLAN.md](docs/IMPLEMENTATION_PLAN.md) — Hoja de ruta por fases y estado actual.
- [docs/DECISIONS.md](docs/DECISIONS.md) — Registro de Decisiones Arquitectónicas (ADRs).

---

## Versiones Verificadas y Compatibilidad Oficial

Compatibilidad contrastada con la documentación oficial de **JHipster 8.11.0**, **Spring Boot 3.4** (`docs.spring.io`), **Angular 19** (`angular.dev`), **Playwright** y **Elastic 8.17**:

| Componente              | Versión instalada / configurada                         | Compatibilidad oficial verificada                                                   |
| ----------------------- | ------------------------------------------------------- | ----------------------------------------------------------------------------------- |
| **JHipster**            | `8.11.0`                                                | Monolito Spring Boot 3.4.5 + Angular 19.2.9 + Liquibase + JWT                       |
| **Java (JDK)**          | `21.0.4` LTS (Eclipse Temurin)                          | Spring Boot 3.4 requiere Java >= 17 y soporta plenamente Java 21 LTS                |
| **Apache Maven**        | `3.9.16` + Maven Wrapper (`./mvnw`)                     | Spring Boot 3.4 requiere Maven >= 3.6.3                                             |
| **Spring Boot**         | `3.4.5`                                                 | Gestionado por JHipster 8.11.0                                                      |
| **Node.js**             | `v22.20.0` LTS (`engines.node >= 22.15.0`)              | Angular 19 soporta `^18.19.1 \|\| ^20.11.1 \|\| ^22.0.0`                            |
| **npm**                 | `10.9.3`                                                | Compatible con Node 22 LTS y `package-lock.json` (`npm ci`)                         |
| **Angular / CLI / SW**  | `19.2.9` / `19.2.10` / `@angular/service-worker 19.2.9` | Compatible con TypeScript `5.8.3` y RxJS `7.8.2`                                    |
| **PostgreSQL**          | `17.4` (Docker Compose, Testcontainers y CI)            | Paridad dev/test/prod sin H2 (Twelve-Factor Factor X)                               |
| **Playwright**          | `@playwright/test 1.56.1` (Chromium)                    | Pruebas E2E y validación real de Service Worker / offline                           |
| **ELK Stack + Encoder** | Elastic `8.17.3` + `logstash-logback-encoder 8.1`       | Stack independiente (`src/main/docker/elk.yml`), logs JSON a `stdout`               |
| **Docker / Compose**    | `29.9.2` / `v5.6.1`                                     | `src/test/resources/docker-java.properties` fija `api.version=1.44` para Docker 29+ |

> **Nota sobre Java en el entorno local**: Si el host tiene Java 25 como versión por defecto en SDKMAN, activar Java 21 LTS antes de ejecutar Maven:
>
> ```bash
> export JAVA_HOME="$HOME/.sdkman/candidates/java/21.0.4-tem"
> export PATH="$JAVA_HOME/bin:$PATH"
> ```

---

## Instalación y Configuración (Twelve-Factor Factor III)

1. **Clonar el repositorio e instalar dependencias reproducibles**:
   ```bash
   npm ci
   ```
2. **Configurar variables de entorno locales** (nunca commitear `.env`):
   ```bash
   cp .env.example .env
   ```
3. **Generar un secreto JWT Base64 (>= 512 bits)** y cargarlo en `JHIPSTER_SECURITY_AUTHENTICATION_JWT_BASE64_SECRET` dentro de `.env`:
   ```bash
   openssl rand -base64 64 | tr -d '\n' && echo ""
   ```
4. **Parámetros configurables de negocio** (en `application.yml` con overrides por entorno):
   - `AULARESERV_TIMEZONE` (default `America/Argentina/Buenos_Aires`)
   - `AULARESERV_OPENING_HOUR` (`8`) / `AULARESERV_CLOSING_HOUR` (`21`)
   - `AULARESERV_STUDENT_MAX_ACTIVE_RESERVATIONS` (`2`) / `AULARESERV_STUDENT_MAX_ADVANCE_DAYS` (`7`)
   - `AULARESERV_PROFESSOR_MAX_ACTIVE_RESERVATIONS` (`5`) / `AULARESERV_PROFESSOR_MAX_ADVANCE_DAYS` (`30`)
   - `JHIPSTER_LOGGING_USE_JSON_FORMAT` (`true` en `prod`, configurable en `dev`)

_(Si el puerto `5432` ya está ocupado en el equipo local, configurar `POSTGRES_PORT=5433` y `SPRING_DATASOURCE_URL=jdbc:postgresql://localhost:5433/aulaReserv` en `.env`.)_

---

## Ejecución de la Aplicación

### Modo Desarrollo

1. Levantar PostgreSQL 17.4 con Docker Compose:
   ```bash
   docker compose --env-file .env -f src/main/docker/postgresql.yml up -d --wait
   ```
2. Compilar el frontend Angular (desarrollo):
   ```bash
   npm run webapp:build:dev
   ```
3. Iniciar Spring Boot con las variables de `.env`:
   ```bash
   set -a && source .env && set +a
   ./mvnw -Dskip.installnodenpm -Dskip.npm
   ```
   _(Opcional: `npm start` en otra terminal para desarrollo Angular con recarga en vivo.)_

La aplicación queda disponible en `http://localhost:8080` y los probes de salud en `http://localhost:8080/management/health` (`/liveness`, `/readiness`).

Para detener PostgreSQL de desarrollo:

```bash
docker compose --env-file .env -f src/main/docker/postgresql.yml down -v
```

### Build y Ejecución de Producción (con PWA y Service Worker activo)

1. Compilar el bundle Angular de producción (`ngsw-worker.js`, `ngsw.json`, `manifest.webmanifest`):
   ```bash
   npm run webapp:prod
   ```
2. Empaquetar el JAR ejecutable inmutable de producción:
   ```bash
   ./mvnw -ntp package -Pprod -DskipTests -Dskip.installnodenpm -Dskip.npm --batch-mode
   ```
   _(En repositorios sin commits iniciales, añadir `-Dmaven.gitcommitid.skip=true`.)_
3. Ejecutar el JAR contra PostgreSQL:
   ```bash
   set -a && source .env && set +a
   SPRING_PROFILES_ACTIVE=prod java -jar target/aula-reserv-0.0.1-SNAPSHOT.jar
   ```

### Cuentas Iniciales en Entorno `dev` / `test`

| Login                                                    | Contraseña | Rol (`jhi_authority`) | Contexto Liquibase                                   |
| -------------------------------------------------------- | ---------- | --------------------- | ---------------------------------------------------- |
| `admin`                                                  | `admin`    | `ROLE_ADMIN`          | Todos los contextos (rotar contraseña en producción) |
| `coord.academico`                                        | `admin`    | `ROLE_ADMIN`          | Solo `dev`                                           |
| `teacher`                                                | `user`     | `ROLE_TEACHER`        | Solo `dev, test`                                     |
| `prof.martinez`, `prof.gomez`, `prof.silva`              | `user`     | `ROLE_TEACHER`        | Solo `dev`                                           |
| `student`                                                | `user`     | `ROLE_STUDENT`        | Solo `dev, test`                                     |
| `est.rodriguez`, `est.lopez`, `est.perez`, `est.morales` | `user`     | `ROLE_STUDENT`        | Solo `dev`                                           |

El auto-registro público (`/account/register` → `POST /api/register`) crea cuentas activas (`activated = true`) forzando exclusivamente el rol `ROLE_STUDENT`.

Además, en el contexto Liquibase `dev` (`20261212000100_seed_dev_demo_data.xml` y `20261212000200_seed_dev_extended_demo.xml`), se cargan automáticamente **11 usuarios**, **12 espacios universitarios** (aulas, laboratorios, salas de estudio y auditorios en estados `AVAILABLE`, `MAINTENANCE` e `INACTIVE`) y **15 reservas de ejemplo** cubriendo todos los estados (`CONFIRMED`, `PENDING` —incluyendo un par superpuesto en `AULA-105` para demostrar conflictos `409`—, `REJECTED`, `CANCELLED` y `COMPLETED`), sin contaminar los entornos `prod` ni `test`/`e2e`.

---

## Observabilidad Centralizada (ELK Stack Opcional)

ELK (`Elasticsearch`, `Logstash`, `Filebeat`, `Kibana` `8.17.3`) se despliega de forma **independiente** (`src/main/docker/elk.yml`) para no consumir memoria durante desarrollo cotidiano. La aplicación funciona con normalidad aunque ELK no esté levantado.

```bash
# Levantar stack ELK + importar template de índices y dashboard de 6 paneles en Kibana
docker compose --env-file .env -f src/main/docker/elk.yml up -d --wait

# Detener y liberar recursos
docker compose --env-file .env -f src/main/docker/elk.yml down
```

Consultar [docs/OBSERVABILITY_ELK.md](docs/OBSERVABILITY_ELK.md) para la captura de logs JSON de `stdout`, variables `ELASTIC_PASSWORD` / `KIBANA_SYSTEM_PASSWORD`, paneles del dashboard y guía de troubleshooting.

---

## Ejecución de Pruebas y Verificaciones Locales

### 1. Linting y análisis estático (ESLint + Checkstyle + Spotless)

```bash
npm run lint
./mvnw -ntp checkstyle:check spotless:check -Dskip.installnodenpm -Dskip.npm --batch-mode
```

### 2. Pruebas unitarias Frontend con cobertura (Jest)

```bash
npm test
```

Reporte de cobertura y JUnit XML en `target/test-results/`.

### 3. Pruebas unitarias Backend con cobertura (JUnit 5 + Mockito + ArchUnit + JaCoCo)

```bash
./mvnw -ntp test -Dskip.installnodenpm -Dskip.npm --batch-mode
```

Reporte JaCoCo en `target/site/jacoco/index.html` y resultados Surefire en `target/surefire-reports/`.

### 4. Pruebas de integración Backend y cobertura combinada JaCoCo (Unit + Integration)

```bash
./mvnw -ntp verify -Dskip.installnodenpm -Dskip.npm --batch-mode
```

Genera los reportes JaCoCo:

- Unitarios: `target/site/jacoco/index.html`
- Integración (PostgreSQL 17.4 Testcontainers + Concurrencia + RBAC/IDOR): `target/site/jacoco-it/index.html`
- **Cobertura combinada (Unit + Integration)**: `target/site/jacoco-merged/index.html`

_(Para ejecutar únicamente las pruebas de integración: `./mvnw -ntp test-compile jacoco:prepare-agent-integration failsafe:integration-test failsafe:verify jacoco:report-integration -Dskip.installnodenpm -Dskip.npm --batch-mode`.)_

### 5. Pruebas End-to-End con Playwright (Chromium + PostgreSQL E2E aislado + Build PWA de Producción)

```bash
npm run webapp:prod
npm run e2e:db:up
npm run e2e
npm run e2e:db:down
```

Ejecuta los 10 escenarios (`E2E-01` a `E2E-10`), incluyendo consulta offline real y bloqueo de mutaciones sin red. El reporte HTML queda en `target/playwright-report/index.html` (`npm run e2e:report`) y las trazas/capturas ante fallos en `target/playwright-results/`.

---

## Integración Continua (GitHub Actions)

El pipeline está definido en [`.github/workflows/ci.yml`](.github/workflows/ci.yml) y se dispara automáticamente ante `push` y `pull_request` sobre `main` y `develop` (además de `workflow_dispatch`). No incluye despliegue continuo (CD).

```mermaid
flowchart TB
    Trigger["Push / Pull Request (main, develop)"] --> L["lint-and-unit\nESLint · Checkstyle · Spotless · Jest · JUnit 5 + JaCoCo"]
    Trigger --> S["dependency-security\nnpm audit prod · Trivy SCA & Secrets"]
    L --> I["integration-tests\nFailsafe · PostgreSQL 17.4 Testcontainers · JaCoCo IT"]
    L --> B["build-prod\nAngular PWA · Maven -Pprod JAR · Modernizer"]
    I --> B
    B --> E["e2e-tests\nPostgreSQL 17.4 · Playwright Chromium · E2E-01..E2E-10"]
    S --> R["Artefactos publicados\nCobertura · Surefire/Failsafe · Seguridad · Playwright HTML/Trazas"]
    E --> R
```

### Seguridad, Permisos y Secretos del Pipeline

- **Permisos mínimos**: `permissions: contents: read` a nivel global del workflow (sin permisos de escritura).
- **Sin enmascaramiento de errores**: ningún paso obligatorio utiliza `continue-on-error`; cualquier fallo de compilación, lint, test, vulnerabilidad `CRITICAL` con parche disponible o secreto filtrado detiene el pipeline (y el reporte completo `CRITICAL,HIGH,MEDIUM` se publica como artefacto).
- **GitHub Secrets opcionales para E2E** (Settings → Secrets and variables → Actions):
  - `E2E_POSTGRES_USER` (usuario de la base PostgreSQL efímera del job `e2e-tests`; fallback efímero de CI si no se define).
  - `E2E_POSTGRES_PASSWORD` (contraseña efímera del job `e2e-tests`; fallback efímero de CI si no se define).
  - `E2E_JWT_SECRET` (clave Base64 >= 512 bits para el perfil `prod,e2e`; si se omite, `e2e/start-e2e-server.sh` genera un secreto aleatorio efímero de 512 bits por ejecución).
- **Artefactos descargables** (retención de 14 días, publicados con `if: ${{ !cancelled() }}` para preservar evidencia incluso ante fallos):
  - `unit-test-and-coverage-reports` (`target/surefire-reports/`, `target/site/jacoco/`, `target/test-results/`)
  - `integration-test-and-coverage-reports` (`target/failsafe-reports/`, `target/site/jacoco-it/`)
  - `dependency-security-reports` (`target/security-reports/trivy-fs-report.json`, `npm-audit-prod.json`)
  - `playwright-e2e-reports` (`target/playwright-report/`, `target/playwright-results/`)
