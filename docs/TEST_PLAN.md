# Plan de Pruebas y Aseguramiento de Calidad — AulaReserv

Este documento define la estrategia integral de testing para **AulaReserv**, cubriendo pruebas unitarias, de integración contra PostgreSQL real, End-to-End (E2E) con **Playwright**, verificación de seguridad, capacidades **PWA** y ejecución automatizada en **GitHub Actions**.

---

## 1. Estrategia: Pirámide de Pruebas

| Nivel                           | Herramientas                                                 | Objetivo Principal                                                                                                                            | Frecuencia de Ejecución                 |
| ------------------------------- | ------------------------------------------------------------ | --------------------------------------------------------------------------------------------------------------------------------------------- | --------------------------------------- |
| **1. Unitarias (Base)**         | JUnit 5 + Mockito (Backend), Jest (Frontend Angular)         | Verificar reglas de negocio (`RN-*`), validaciones temporales, mappers, servicios y componentes aislados con feedback rápido.                 | Local (cada cambio) y CI (cada push/PR) |
| **2. Integración (Medio)**      | Spring Boot Test + MockMvc + **Testcontainers (PostgreSQL)** | Verificar endpoints REST, Liquibase, seguridad RBAC/IDOR (`401`/`403`), serialización RFC 7807 y concurrencia real en PostgreSQL (`RNF-01`).  | Local (antes de PR) y CI (cada PR)      |
| **3. End-to-End (Cúspide)**     | **Playwright** (Chromium + viewport móvil/desktop)           | Validar recorridos completos de usuario por rol (`Estudiante`, `Profesor`, `Administrador`), UX de errores de conflicto y comportamiento PWA. | CI (cada PR a `main`) y pre-release     |
| **4. Calidad, Seguridad y PWA** | Secret scanning, SCA, SAST, chequeo PWA/Lighthouse           | Prevenir vulnerabilidades, fugas de secretos y regresiones de instalabilidad PWA.                                                             | CI (cada PR y programado)               |

---

## 2. Alcance de Pruebas Unitarias

### 2.1 Backend (Spring Boot — JUnit 5 + Mockito)

- **Reglas de Espacios (`RN-01` a `RN-05`)**:
  - Normalización y unicidad de código de espacio.
  - Rechazo de capacidad `<= 0` o campos obligatorios vacíos.
  - Bloqueo de reservas sobre espacios `MAINTENANCE` o `INACTIVE`.
  - Bloqueo de borrado físico con historial y validación ante reservas futuras activas.
- **Reglas Temporales y de Solapamiento (`RN-06` a `RN-11`)**:
  - `startTime >= endTime`, fechas en el pasado, bloques no alineados a 1 hora exacta (`:00`), reservas fuera de `08:00–21:00` o cruzando medianoche (usando `Clock` inyectable para determinismo total).
  - Permisión explícita de reservas de larga duración dentro de `08:00–21:00` (ej. `08:00–21:00`, sin límite máximo de duración).
  - Cálculo de intersección `[startTime, endTime)`: solapamiento parcial, total, contenido (tanto contra `CONFIRMED` como `PENDING`) y adyacencia contigua permitida (`10:00–11:00` y `11:00–12:00`).
- **Reglas de Rol, Cupos, Auto-Registro y Aprobación (`RN-12` a `RN-22`)**:
  - Restricción `professor_only = true` bloqueando `ROLE_STUDENT` y permitiendo `ROLE_TEACHER`/`ROLE_ADMIN`.
  - Cuotas configurables de reservas futuras activas (`CONFIRMED` + `PENDING`) y prevención de reservas simultáneas del mismo usuario en distintos espacios.
  - Creación en estado `PENDING` para espacios con `requires_approval = true` (no-admin) y `CONFIRMED` para espacios estándar o creados por Administrador.
  - Transiciones `PENDING -> CONFIRMED`, `PENDING -> REJECTED` (motivo obligatorio), cancelación propia sin plazo mínimo antes de `startTime` e inmutabilidad de estados terminales.
  - Auto-registro `/api/register` asignando exclusivamente `ROLE_STUDENT` e ignorando autoridades enviadas por el cliente.

### 2.2 Frontend (Angular — Jest)

- Validadores de formularios reactivos (rango horario válido, motivo obligatorio, capacidad positiva).
- Servicios HTTP y manejo de respuestas RFC 7807 (mapeo de `errorKey` a mensajes de usuario).
- `Route Guards` y directivas de visibilidad por rol (`ROLE_STUDENT`, `ROLE_TEACHER`, `ROLE_ADMIN`).
- Servicio de detección de conectividad (`online`/`offline`) y deshabilitación de formularios de escritura sin red.

---

## 3. Alcance de Pruebas de Integración (PostgreSQL Real)

> Siguiendo **Twelve-Factor Factor X (Dev/Prod Parity)**, todas las pruebas de integración se ejecutan contra un contenedor **PostgreSQL real vía Testcontainers**, ejecutando las migraciones de **Liquibase** reales.

### Escenarios Obligatorios

1. **Migraciones Liquibase**: Arranque limpio del esquema (`jhi_user`, `jhi_authority`, `space`, `reservation`, índices y extensión `btree_gist` si aplica `ADR-04`).
2. **Concurrencia Real (`RNF-01`)**: Lanzar al menos 10 hilos simultáneos intentando reservar el mismo `Space` en idéntica franja horaria mediante `ExecutorService` + `CountDownLatch`; verificar exactamente **1 respuesta `201 Created`**, **9 respuestas `409 Conflict`** y exactamente **1 fila activa** en `reservation`.
3. **Seguridad RBAC, Auto-Registro y Anti-IDOR (`CA-05`, `CA-SEC-01`, `CA-SEC-02`)**:
   - Sin token: `401 Unauthorized` en todos los endpoints protegidos.
   - Auto-registro (`POST /api/register`) enviando `authorities: ["ROLE_ADMIN"]`: persiste exclusivamente `ROLE_STUDENT`.
   - `Estudiante` intentando reservar espacio `professor_only = true`, crear/editar `/api/spaces` o aprobar/rechazar reservas: `403 Forbidden`.
   - `Profesor` intentando `POST /api/spaces`, `GET /api/reservations` (global) o `/approve`/`/reject`: `403 Forbidden`.
   - `Estudiante A` intentando ver o cancelar una reserva de `Estudiante B`: `403 Forbidden`.
   - `Estudiante` enviando `userId` de otro usuario al crear reserva: el titular persistido sigue siendo `Estudiante`.
4. **Filtros y Disponibilidad**: Verificación de consulta de disponibilidad sin exponer `email` ni datos privados de otros usuarios.
5. **Logs Estructurados**: Validación de que se emite JSON válido con `correlationId` y sin credenciales ni tokens en la salida capturada.

---

## 4. Suite de Pruebas End-to-End (Playwright)

### Arquitectura de la Suite Playwright

- Organización mediante **Page Object Model (POM)**: páginas separadas para `LoginPage`, `SpacesPage`, `AvailabilityPage`, `MyReservationsPage`, `AdminSpacesPage`, `AdminReservationsPage`.
- **Fixtures de autenticación por rol** (`student`, `professor`, `admin`) con datos determinísticos sembrados en el entorno de pruebas.
- Configuración de evidencia automática en CI: **screenshots, video y Playwright Trace** en caso de fallo, publicados como artefactos de GitHub Actions.

### Escenarios E2E Críticos

| ID         | Actor                        | Escenario End-to-End                                                                                                                                                                                                     | Resultado Esperado                                                                                                        |
| ---------- | ---------------------------- | ------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------ | ------------------------------------------------------------------------------------------------------------------------- |
| **E2E-01** | Estudiante                   | Login, búsqueda de espacio habilitado, creación de reserva válida y verificación en "Mis Reservas".                                                                                                                      | Reserva visible con estado `CONFIRMED` y franja marcada como ocupada.                                                     |
| **E2E-02** | Estudiante                   | Intento de reservar sobre una franja ya ocupada (conflicto).                                                                                                                                                             | Mensaje claro de conflicto (`409`), sin duplicación en "Mis Reservas".                                                    |
| **E2E-03** | Estudiante                   | Creación de reserva contigua (`10:00–11:00` y `11:00–12:00`).                                                                                                                                                            | Ambas reservas confirmadas exitosamente.                                                                                  |
| **E2E-04** | Estudiante                   | Cancelación de reserva propia y verificación de liberación de franja.                                                                                                                                                    | Estado cambia a `CANCELLED` y la franja vuelve a figurar disponible.                                                      |
| **E2E-05** | Estudiante                   | Intento de navegación directa a rutas administrativas (`/admin/spaces`, `/admin/users`).                                                                                                                                 | Acceso bloqueado/redirigido y sin posibilidad de mutar datos.                                                             |
| **E2E-06** | Profesor                     | Login, reserva de espacio habilitado para docentes (ej. `LABORATORY`/`AUDITORIUM`) y consulta de sus reservas.                                                                                                           | Reserva confirmada correctamente.                                                                                         |
| **E2E-07** | Administrador                | Alta de nuevo espacio, edición de capacidad y cambio de estado a `MAINTENANCE`.                                                                                                                                          | Espacio visible en administración; oculto/no reservable para Estudiante.                                                  |
| **E2E-08** | Administrador                | Visualización global de reservas y cancelación de reserva de un Estudiante con motivo obligatorio.                                                                                                                       | Validación impide cancelar sin motivo; al completarlo, la reserva queda `CANCELLED` con motivo visible.                   |
| **E2E-09** | Todos (PWA)                  | Verificación de `manifest.webmanifest`, registro de Service Worker y simulación de modo `offline` (`context.setOffline(true)`).                                                                                          | App Shell visible, indicador de desconexión activo y botón de crear reserva deshabilitado.                                |
| **E2E-10** | Responsive                   | Flujo principal de consulta y reserva en viewport móvil (`390x844`).                                                                                                                                                     | Navegación usable sin solapamientos visuales ni controles inaccesibles.                                                   |
| **E2E-11** | No Autenticado -> Estudiante | Auto-registro público desde `/register`, login con la nueva cuenta y reserva en espacio `professor_only = false`.                                                                                                        | Cuenta creada con `ROLE_STUDENT`, reserva exitosa y bloqueo en espacios docentes o admin.                                 |
| **E2E-12** | Profesor + Administrador     | Profesor solicita reserva en espacio con `requires_approval = true` (`PENDING`); otro usuario ve franja bloqueada; Admin aprueba una solicitud (`CONFIRMED`) y rechaza otra con motivo (`REJECTED`) liberando su franja. | Transiciones `PENDING -> CONFIRMED` y `PENDING -> REJECTED` visibles en ambos roles con liberación inmediata al rechazar. |

---

## 5. Integración en GitHub Actions (Pipeline de Calidad)

```mermaid
flowchart LR
    Trigger["Push / Pull Request"] --> LintBuild["Job 1: Lint & Build (Backend + Angular PWA)"]
    LintBuild --> UnitTests["Job 2: Unit Tests (JUnit 5 + Jest)"]
    LintBuild --> SecScan["Job 3: Security Checks (Secrets + SCA + SAST)"]
    UnitTests --> IntTests["Job 4: Integration Tests (Testcontainers PostgreSQL)"]
    IntTests --> E2E["Job 5: Playwright E2E (App + PostgreSQL)"]
    E2E --> Artifacts["Publicar Reportes (Cobertura + Playwright Traces)"]
```

### Reglas de Ejecución en CI

- Todo Pull Request hacia `main` requiere los 5 jobs en verde antes del merge.
- Las pruebas Playwright corren contra la aplicación empaquetada (build real de producción incluyendo Service Worker) conectada a una instancia limpia de PostgreSQL en el runner de GitHub Actions.
- En caso de fallo de Playwright, los reportes HTML y traces se suben automáticamente como artefactos del workflow para depuración inmediata.

---

## 6. Gestión de Datos de Prueba

- **Determinismo temporal**: Usar fechas relativas controladas (ej. "mañana a las 10:00" dentro de la franja institucional) y `Clock` inyectable en unit tests para evitar fallos por ejecución en horarios nocturnos o fines de semana.
- **Aislamiento**: Cada test de integración limpia o aísla sus datos; los specs E2E crean espacios/reservas únicos o reinician el estado conocido para poder ejecutarse en paralelo o repetidamente sin _flakiness_.
- **Cero dependencias externas**: Las pruebas no dependen de internet ni de servicios externos no controlados.

---

## 7. Criterios de Salida y Métricas Objetivo

_(Umbrales numéricos propuestos — ajustar si se define otro criterio académico en la validación inicial)_:

- **0 pruebas fallidas** en unitarias, integración y Playwright E2E en `main`.
- **Cobertura de código backend**: >= 80% de líneas en capa de servicio/reglas de negocio (`RN-*`).
- **Cobertura de código frontend**: >= 70% en servicios, guards y validadores.
- **100% de las reglas de negocio (`RN-01` a `RN-22`)** y **100% de los casos de la matriz de permisos** cubiertos por al menos un test automatizado.
- **0 vulnerabilidades críticas/altas** abiertas sin mitigación documentada.
