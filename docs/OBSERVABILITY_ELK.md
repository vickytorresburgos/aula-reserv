# Observabilidad y Centralización de Logs con ELK — AulaReserv

Este documento describe la arquitectura de logging estructurado JSON y el despliegue independiente del stack **ELK 8.17.3** (`Elasticsearch`, `Logstash`, `Kibana` y `Filebeat`) para **AulaReserv**.

---

## 1. Arquitectura de Observabilidad (ADR-07 / Twelve-Factor Factor XI)

```mermaid
flowchart LR
    APP["AulaReserv (Spring Boot + Logback JSON)"] -- "stdout (NDJSON)" --> STREAM["target/logs/aulareserv-stdout.jsonl\n(o stdout Docker)"]
    STREAM --> FB["Filebeat 8.17.3\n(recolector liviano)"]
    FB -- "Beats :5044 (red interna)" --> LS["Logstash 8.17.3\n(validación + sanitización)"]
    LS -- "HTTP Auth (red interna)" --> ES["Elasticsearch 8.17.3\n(127.0.0.1:9200)\nÍndice aulareserv-logs-YYYY.MM.DD"]
    ES --> KB["Kibana 8.17.3\n(127.0.0.1:5601)\nData View + Dashboard"]
```

### Principios de diseño

- **Desacoplamiento total (Factor XI)**: La aplicación emite sus logs en formato **JSON estructurado a `stdout`**. Nunca intenta conectarse a Elasticsearch ni Logstash por defecto, por lo que continúa funcionando con normalidad aunque ELK esté apagado o no disponible.
- **Stack independiente para notebook**: `src/main/docker/elk.yml` se inicia bajo demanda y con límites conservadores de memoria JVM (`Elasticsearch` 384–512 MB, `Logstash` 256–384 MB, `Kibana` 512 MB, `Filebeat` ~40 MB).
- **Seguridad y privacidad**:
  - `Elasticsearch` y `Kibana` escuchan exclusivamente en `127.0.0.1` y requieren autenticación X-Pack (`ELASTIC_PASSWORD` y `KIBANA_SYSTEM_PASSWORD` externalizados por variables de entorno).
  - Jamás se registran contraseñas, tokens JWT, cabeceras `Authorization`, secretos de entorno ni datos personales innecesarios. Además, el pipeline de Logstash aplica una capa adicional de saneamiento (`remove_field`).
- **Consistencia transaccional**: Los eventos exitosos de mutación (`RESERVATION_CREATED`, `RESERVATION_APPROVED`, `RESERVATION_REJECTED`, `RESERVATION_CANCELLED`) se emiten estrictamente en `TransactionSynchronization.afterCommit()`, evitando falsos positivos ante rollbacks.
- **Correlación por solicitud**: `CorrelationIdFilter` lee un `X-Correlation-Id` sanitizado o genera un UUID por solicitud, lo propaga en `MDC` (`correlationId`) y lo devuelve en la cabecera HTTP de respuesta.

---

## 2. Contrato de Eventos y Esquema JSON

```json
{
  "timestamp": "2026-12-09T23:55:00.123Z",
  "level": "WARN",
  "application": "aulareserv",
  "correlationId": "example-request-id",
  "event": "RESERVATION_CONFLICT",
  "reservationId": 12,
  "spaceId": 3,
  "userLogin": "admin",
  "errorKey": "reservation.overlap",
  "message": "Reservation time conflict"
}
```

| Evento                  |  Nivel  | Origen                                                                   |
| ----------------------- | :-----: | ------------------------------------------------------------------------ |
| `RESERVATION_CREATED`   | `INFO`  | `ReservationService.create` (`afterCommit`)                              |
| `RESERVATION_APPROVED`  | `INFO`  | `ReservationService.approve` (`afterCommit`)                             |
| `RESERVATION_REJECTED`  | `INFO`  | `ReservationService.reject` (`afterCommit`)                              |
| `RESERVATION_CANCELLED` | `INFO`  | `ReservationService.cancel` (`afterCommit`)                              |
| `RESERVATION_CONFLICT`  | `WARN`  | Solapamiento (`409`), cuota, espacio no disponible o restricción `23P01` |
| `INVALID_RESERVATION`   | `WARN`  | Errores de validación de negocio/entrada (`400`) en reservas             |
| `ACCESS_DENIED`         | `WARN`  | `403` en `SecurityConfiguration`, `@PreAuthorize` o `ReservationService` |
| `AUTHENTICATION_FAILED` | `WARN`  | Credenciales inválidas o JWT ausente/inválido (`401`)                    |
| `APPLICATION_ERROR`     | `ERROR` | Excepciones no controladas `5xx` en `ExceptionTranslator`                |

---

## 3. Comandos de Despliegue Independiente

### 3.1 Definir credenciales ELK (sin commitear)

Exportar en la sesión o definir en `.env` local (tomando como plantilla `.env.example`):

```bash
export ELASTIC_PASSWORD="tu-password-elastic-seguro"
export KIBANA_SYSTEM_PASSWORD="tu-password-kibana-seguro"
```

### 3.2 Iniciar el stack ELK independiente

```bash
mkdir -p target/logs
docker compose -f src/main/docker/elk.yml up -d
```

Los contenedores `elk-es-init` y `elk-kibana-init` configuran automáticamente:

1. Contraseña del usuario `kibana_system`.
2. Index Template `aulareserv-logs` para `aulareserv-logs-*`.
3. Data View `AulaReserv Logs` (`aulareserv-logs-*`) y el Dashboard **`AulaReserv — Observabilidad de Reservas y Seguridad`** con los 6 paneles:
   - Reservas creadas
   - Reservas aprobadas
   - Conflictos de horarios
   - Accesos no autorizados
   - Eventos por nivel
   - Evolución temporal de eventos

### 3.3 Ejecutar AulaReserv enviando su `stdout` JSON al recolector Filebeat

```bash
mkdir -p target/logs
./mvnw -Dskip.installnodenpm -Dskip.npm 2>&1 | tee -a target/logs/aulareserv-stdout.jsonl
```

_(Si ELK no está iniciado, AulaReserv simplemente escribe a `stdout` y continúa operando sin ningún error ni latencia.)_

### 3.4 Acceder a Kibana

- URL local protegida: `http://127.0.0.1:5601`
- Usuario: `elastic` / Contraseña: `${ELASTIC_PASSWORD}`
- Dashboard directo: `http://127.0.0.1:5601/app/dashboards#/view/aulareserv-observability-dashboard`

### 3.5 Detener ELK y liberar memoria de la notebook

```bash
docker compose -f src/main/docker/elk.yml down
# (Agregar -v si se desea eliminar también los índices almacenados en es_data)
```

---

## 4. Troubleshooting

| Síntoma                                                                          | Causa probable                                                                                              | Solución                                                                                                                                                                             |
| -------------------------------------------------------------------------------- | ----------------------------------------------------------------------------------------------------------- | ------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------ |
| `elasticsearch` se reinicia o tarda en pasar a `healthy`                         | Memoria insuficiente o `vm.max_map_count` bajo en Linux                                                     | Verificar `docker logs aulareserv-elk-elasticsearch-1`; si indica `max virtual memory areas`, ejecutar `sudo sysctl -w vm.max_map_count=262144`.                                     |
| `kibana` responde `503` o `Kibana server is not ready yet`                       | Sigue inicializando tras el arranque de Elasticsearch                                                       | Esperar 30–60 s y chequear `docker compose -f src/main/docker/elk.yml ps` hasta que `kibana` esté `healthy` y `elk-kibana-init` termine con código `0`.                              |
| Los eventos no aparecen en `aulareserv-logs-*`                                   | No se redirigió `stdout` a `target/logs/aulareserv-stdout.jsonl` o `JHIPSTER_LOGGING_USE_JSON_FORMAT=false` | Confirmar que `target/logs/aulareserv-stdout.jsonl` contiene líneas JSON válidas y revisar `docker logs aulareserv-elk-filebeat-1` y `aulareserv-elk-logstash-1`.                    |
| Error `mapper_parsing_exception` o `document_parsing_exception` en campo `event` | Colisión con el modo ECS `event.original` de Logstash 8.x o índice creado antes del template                | Verificar `PIPELINE_ECS_COMPATIBILITY=disabled` en `elk.yml` y la guarda `if [event][original]` en `aulareserv.conf`; si el índice ya existía, eliminarlo y reiniciar `elk-es-init`. |
| Quiero logs legibles en consola sin JSON en una sesión puntual                   | Preferencia de lectura local                                                                                | Exportar `JHIPSTER_LOGGING_USE_JSON_FORMAT=false` sin modificar código ni recompilar.                                                                                                |
