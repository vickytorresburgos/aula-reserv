# Reglas de Negocio — AulaReserv

Este documento formaliza las reglas de negocio (`RN-*`) que gobiernan el dominio de **AulaReserv**, actualizadas según los ADRs aprobados en `docs/DECISIONS.md`. Todas las reglas aquí especificadas deben aplicarse obligatoriamente en el **backend (Spring Boot)** y estar cubiertas por pruebas unitarias y de integración.

> **Configurabilidad (Twelve-Factor Factor III)**: Los parámetros operativos (franja horaria, cuotas activas y ventanas de antelación por rol) se externalizan mediante propiedades/variables de entorno para ajustarse sin recompilar el sistema.

---

## 1. Reglas de Gestión de Espacios (`Space`)

- **RN-01 — Unicidad de código de espacio**: Cada `Space` debe tener un `code` único (insensible a mayúsculas/minúsculas, normalizado en mayúsculas, ej. `AULA-101`). Intentar crear o renombrar un espacio con un código existente debe retornar `409 Conflict`.
- **RN-02 — Capacidad válida y atributos obligatorios**: Todo `Space` debe poseer nombre no vacío, tipo válido (`CLASSROOM`, `LABORATORY`, `STUDY_ROOM`, `AUDITORIUM`), ubicación no vacía, `capacity >= 1`, `professor_only` (booleano) y `requires_approval` (booleano).
- **RN-03 — Disponibilidad operativa para reservar**: Solo los espacios en estado `AVAILABLE` pueden recibir nuevas reservas. Los espacios en estado `MAINTENANCE` o `INACTIVE` no son reservables y se ocultan del flujo de reserva para Estudiantes y Profesores.
- **RN-04 — Prohibición de borrado físico con historial**: Un `Space` que posea reservas asociadas (pasadas o futuras) no puede eliminarse físicamente para preservar la trazabilidad histórica y auditoría; en su lugar, el Administrador debe pasarlo a estado `INACTIVE`.
- **RN-05 — Protección de reservas futuras al desactivar o pasar a mantenimiento**: Si el Administrador intenta cambiar un espacio a `INACTIVE` o `MAINTENANCE` mientras existen reservas futuras activas (`CONFIRMED` o `PENDING`), el sistema debe impedir la operación por defecto e informar las reservas afectadas para que sean rechazadas o canceladas explícitamente con motivo administrativo (`RN-16`, `RN-21`) antes de inhabilitar el espacio.

---

## 2. Reglas Temporales y de Exclusividad (`Reservation`)

- **RN-06 — Consistencia cronológica**: En toda reserva debe cumplirse estrictamente `startTime < endTime`.
- **RN-07 — Prohibición de reservas en el pasado**: No se permite crear una reserva cuya `startTime` sea anterior o igual al instante actual del servidor (`now` en UTC).
- **RN-08 — Bloques exactos de 1 hora y sin límite máximo de duración (`ADR-09` aprobado)**:
  - Tanto `startTime` como `endTime` deben alinearse a horas exactas (minutos y segundos en `:00`, ej. `09:00`, `10:00`, `14:00`).
  - Duración mínima: **1 hora** (múltiplos enteros de 1 hora).
  - **Sin límite máximo de duración**: un usuario puede reservar tantos bloques contiguos de 1 hora como desee dentro de la misma jornada operativa (`08:00–21:00`), sujeto a disponibilidad del espacio.
- **RN-09 — Exclusividad y no solapamiento (Intervalo semiabierto)**: Un mismo `Space` no puede tener dos reservas **confirmadas (`CONFIRMED`)** cuyos intervalos `[startTime, endTime)` se intersecten.
  - Condición de solapamiento: `A.startTime < B.endTime AND A.endTime > B.startTime`.
  - Consecuencia: las reservas **contiguas** (ej. `10:00–11:00` y `11:00–12:00`) **sí están permitidas** y pueden aprobarse ambas.
  - Toda solicitud nueva nace en estado **`PENDING`** (se rechaza con `409 Conflict` si ya existe una reserva `CONFIRMED` superpuesta). Pueden existir solicitudes `PENDING` competidoras sobre un mismo horario libre hasta que un Administrador apruebe una; al aprobarse, cualquier otra solicitud `PENDING` superpuesta recibirá `409 Conflict` si se intenta aprobar.
  - Esta regla se garantiza de forma atómica frente a aprobaciones concurrentes mediante bloqueo pesimista sobre `Space` (`SELECT ... FOR UPDATE`), re-validación completa dentro de `@Transactional` y restricción física `EXCLUDE USING gist` en PostgreSQL (`WHERE status = 'CONFIRMED'`, `ADR-04`).
- **RN-10 — Franja horaria institucional (`ADR-09` aprobado)**: Las reservas solo pueden iniciar desde las **08:00** y finalizar como máximo a las **21:00** dentro del mismo día calendario (no cruzan medianoche), evaluado en la zona horaria institucional configurable (`AULARESERV_TIMEZONE`, persistiendo siempre en UTC).
- **RN-11 — Ventana máxima de antelación configurable (`ADR-03` aprobado)**: No se permite reservar con una anticipación superior a la ventana configurada por rol mediante variables de entorno (valores iniciales sugeridos: **7 días** para Estudiantes, **30 días** para Profesores, sin límite operativo para Administradores).

---

## 3. Reglas por Rol, Auto-Registro y Propiedad (`User` / RBAC)

- **RN-12 — Usuario activo y roles exclusivos de negocio (`ADR-05` aprobado)**: Solo usuarios registrados en `jhi_user` con `activated = true` y un rol de negocio válido (`ROLE_STUDENT`, `ROLE_TEACHER` o `ROLE_ADMIN`) pueden operar. Si una cuenta es desactivada, pierde acceso inmediato.
- **RN-13 — Restricción de espacios por rol (`ADR-03` aprobado)**:
  - **Estudiante (`ROLE_STUDENT`)**: Solo puede reservar espacios con `professor_only = false`. Intentar reservar un espacio con `professor_only = true` retorna `403 Forbidden`.
  - **Profesor (`ROLE_TEACHER`)**: Puede reservar cualquier espacio `AVAILABLE` (`professor_only = false` o `true`).
  - **Administrador (`ROLE_ADMIN`)**: Puede reservar cualquier espacio `AVAILABLE` y gestionar el catálogo completo.
- **RN-14 — Cuotas configurables de reservas activas y no autosolapamiento (`ADR-03` aprobado)**:
  - La cantidad máxima de reservas futuras activas (`CONFIRMED` + `PENDING`) por rol es configurable por variables de entorno (valores iniciales sugeridos: **2** para Estudiantes, **5** para Profesores, ilimitado para Administradores).
  - Un mismo usuario (Estudiante o Profesor) no puede tener dos reservas activas solapadas en el mismo horario en **espacios distintos** (evita acaparamiento simultáneo).
- **RN-15 — Propiedad (Ownership) y cancelación propia sin plazo mínimo (`ADR-09` aprobado)**:
  - Estudiantes y Profesores solo pueden consultar y cancelar sus propias reservas (`reservation.user.id == authenticatedUser.id`).
  - Una reserva propia puede cancelarse **en cualquier momento sin plazo mínimo de antelación**, siempre que se encuentre en estado activo (`CONFIRMED` o `PENDING`) y no haya iniciado (`now < startTime`), liberando de inmediato los bloques horarios.
- **RN-16 — Cancelación administrativa auditada**: El Administrador puede cancelar cualquier reserva activa (`CONFIRMED` o `PENDING`, futura o en curso por contingencia) ingresando obligatoriamente un `cancellationReason` no vacío (mínimo 10 caracteres). El sistema registra `cancelledBy`, `cancelledAt` y emite un log de auditoría en ELK.
- **RN-17 — Asignación del titular de reserva**: Al crear una reserva, el backend asigna obligatoriamente el `User` autenticado del contexto de seguridad, ignorando cualquier identificador de usuario enviado en el payload (prevención de suplantación).
- **RN-18 — Motivo obligatorio de reserva**: Toda reserva debe incluir un `purpose` (motivo/actividad) descriptivo no vacío (entre 5 y 250 caracteres).
- **RN-22 — Auto-registro público seguro (`ADR-10` aprobado)**: El endpoint público `/api/register` crea cuentas en `jhi_user` asignando obligatoria y exclusivamente `ROLE_STUDENT`, ignorando cualquier campo de roles/autoridades enviado por el cliente. Solo un `ROLE_ADMIN` puede asignar o promover cuentas a `ROLE_TEACHER` o `ROLE_ADMIN`.

---

## 4. Ciclo de Vida, Aprobación y Estados de `Reservation`

De acuerdo con el motor de reservas (`ADR-02` actualizado), **toda solicitud creada inicia siempre en estado `PENDING`** y pasa a `CONFIRMED` únicamente mediante aprobación administrativa transaccional con control de concurrencia:

```mermaid
stateDiagram-v2
    [*] --> PENDING : "Creación de solicitud (siempre PENDING, titular desde SecurityContext)"
    PENDING --> CONFIRMED : "Aprobación por Administrador (bloqueo pesimista sobre Space + re-validación)"
    PENDING --> REJECTED : "Rechazo por Administrador (reviewReason obligatorio)"
    PENDING --> CANCELLED : "Cancelación por titular o Administrador"
    CONFIRMED --> CANCELLED : "Cancelación antes de startTime (o por Admin con motivo)"
    CONFIRMED --> COMPLETED : "Finalización de endTime (estado derivado)"
    CANCELLED --> [*]
    REJECTED --> [*]
    COMPLETED --> [*]
```

- **RN-19 — Inmutabilidad de estados terminales**: Una reserva en estado `CANCELLED`, `REJECTED` o `COMPLETED` es terminal y no puede reactivarse ni volver a `CONFIRMED` o `PENDING`.
- **RN-20 — Desactivación de usuario con reservas futuras**: Si un Administrador desactiva un `User` (`activated = false`), el sistema bloquea la operación con `409 Conflict` si posee reservas futuras activas (`CONFIRMED` o `PENDING`) para asegurar su gestión controlada.
- **RN-21 — Aprobación y rechazo administrativo (`ADR-02`, `ADR-04`)**:
  - Solo un usuario con `ROLE_ADMIN` puede aprobar o rechazar una reserva, y únicamente cuando su estado actual es `PENDING` y `now < startTime`.
  - Al **aprobar**, el servicio adquiere un bloqueo pesimista (`SELECT ... FOR UPDATE`) sobre la fila de `Space`, recarga el estado fresco de la reserva y re-verifica todas las condiciones relevantes dentro de la transacción (`status == PENDING`, `Space == AVAILABLE`, usuario activo, horarios válidos, ausencia de solapamiento con reservas `CONFIRMED` del espacio y del usuario). Si todo es válido, transiciona a `CONFIRMED` registrando `reviewedBy` y `reviewedAt` y valida la restricción física `ex_reservation_no_overlap` en PostgreSQL.
  - Al **rechazar**, se exige un `reviewReason` no vacío (mínimo 10 caracteres); el estado cambia a `REJECTED` registrando `reviewedBy`, `reviewedAt` y `reviewReason`.

---

## 5. Matriz de Casos Borde (Edge Cases)

| Escenario                                                                                     | Regla Aplicada    | Comportamiento Esperado                                             |        Código HTTP         |
| --------------------------------------------------------------------------------------------- | ----------------- | ------------------------------------------------------------------- | :------------------------: |
| Reserva `10:00–11:00` seguida de otra `11:00–12:00` en el mismo espacio                       | `RN-09`           | **Permitida** (intervalos contiguos `[start, end)`)                 |       `201 Created`        |
| Reserva de `08:00–21:00` (13 horas continuas en un mismo día)                                 | `RN-08`, `RN-10`  | **Permitida** (bloques de 1h, sin tope de duración)                 |       `201 Created`        |
| Reserva `10:30–11:30` o `10:00–10:30` (no alineada a bloques exactos de 1h)                   | `RN-08`           | **Rechazada**                                                       |     `400 Bad Request`      |
| Reserva `07:00–09:00` o `20:00–22:00` (fuera de `08:00–21:00`)                                | `RN-10`           | **Rechazada**                                                       | `422 Unprocessable Entity` |
| Nueva reserva que solapa con una reserva en estado `PENDING`                                  | `RN-09`, `RN-21`  | **Rechazada** (`PENDING` bloquea la franja)                         |       `409 Conflict`       |
| Dos usuarios envían `POST /api/reservations` al mismo milisegundo para igual espacio y franja | `RN-09`, `RNF-01` | Exactamente 1 persiste; la otra falla por bloqueo/constraint        |       `201` y `409`        |
| Cancelación propia 2 minutos antes de `startTime`                                             | `RN-15`           | **Permitida** (sin plazo mínimo de antelación)                      |          `200 OK`          |
| Cancelación propia una vez superada `startTime`                                               | `RN-15`           | **Rechazada**                                                       |       `409 Conflict`       |
| Estudiante intenta reservar un espacio con `professor_only = true`                            | `RN-13`           | **Rechazada** + log de acceso denegado                              |      `403 Forbidden`       |
| Profesor reserva un espacio con `requires_approval = true`                                    | `RN-21`           | **Creada en estado `PENDING`**                                      |       `201 Created`        |
| Administrador rechaza reserva `PENDING` sin `reviewReason`                                    | `RN-21`           | **Rechazada**                                                       |     `400 Bad Request`      |
| Estudiante o Profesor intenta llamar a `/approve` o `/reject`                                 | `RN-21`           | **Rechazada** + log de acceso denegado                              |      `403 Forbidden`       |
| Visitante se auto-registra en `/api/register` enviando `authorities: ["ROLE_ADMIN"]`          | `RN-22`           | Se ignoran roles del payload; cuenta creada solo con `ROLE_STUDENT` |       `201 Created`        |
| Reserva sobre espacio en estado `MAINTENANCE` o `INACTIVE`                                    | `RN-03`           | **Rechazada**                                                       |       `409 Conflict`       |
| Usuario cancela o Admin aprueba una reserva que ya está `CANCELLED`/`REJECTED`                | `RN-19`           | **Rechazada** (estado terminal)                                     |       `409 Conflict`       |

---

## 6. Criterios de Aceptación de Reglas de Negocio

- **CA-RN-01**: Cada regla `RN-01` a `RN-22` posee al menos un test unitario positivo y uno negativo en la capa de servicio de Spring Boot.
- **CA-RN-02**: Las reglas de no solapamiento (`RN-09`, cubriendo tanto `CONFIRMED` como `PENDING`) y concurrencia se validan con un test de integración contra PostgreSQL real usando múltiples hilos simultáneos.
- **CA-RN-03**: Todo rechazo de regla de negocio devuelve una respuesta RFC 7807 estructurada con `errorKey` documentado y sin exponer trazas internas.
