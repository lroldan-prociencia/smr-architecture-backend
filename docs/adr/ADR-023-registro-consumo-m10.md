# ADR-023: Registro de consumo de proveedores externos en M10 (`ssg_external`)

- **Estado:** Aceptado
- **Ajustado por ADR-026 (16/12/2026):** el consumidor de `GET /v1/provider-usage-summaries` (§3.5) es M0 `audit-monitoring`, no M09.
- **Fecha:** 2026-12-16
- **Contexto / Módulo afectado:** `external-integrations` (M10): `*-infrastructure` (clientes de proveedores y persistencia), `*-api` (lectura resumida) y `*-bootstrap`. Consumidor de la lectura: `reporting-ai` (M09).
- **Responsables:** Equipo Arquitectura Backend

## 1. Contexto y Problema

Hasta ahora M10 `external-integrations` no tenía esquema propio (`mapa-contextos.md`, ADR-020). La regla buscaba dos cosas:
- que M10 no guarde el estado de los procesos: el análisis de Turnitin, por ejemplo, lo guarda M02;
- que M10 no guarde datos personales: la persona se guarda en M01, y las respuestas con datos personales no van a la caché (ADR-004).

PROCIENCIA propone que M10 registre cada consumo de los proveedores (RENIEC, SUNAT, SUNARP, CTI Vitae, SBS, Turnitin, Scopus, ORCID, Web of Science, SIGA) y su resultado, para tener métricas de consumo.

Hay proveedores con cuota o costo por consulta (RENIEC, Scopus, Turnitin). Para contrastar con ellos hay que saber cuántas consultas se hicieron por proveedor, por API que las pidió y por mes, y con qué resultado. Además, ese dato debe durar meses o años.

**Qué hay en SmartSIG:** el histórico `bytsscom_bytsig.historico_consultas_servicio` (126 173 filas y 65 MB en la base local, desde junio de 2025).

- **Quién lo escribe:** `postulacion.api`, `convocatoria.api` y `core.api` lo insertan directamente.
- **Qué cubre:** cuatro servicios:

  | Servicio | Consultas | Con error |
  | :-- | --: | --: |
  | `CVD` (descarga de CV de DINA) | 49 613 | 21 % |
  | `D` (DINA) | 51 477 | 31 % |
  | `R` (RENIEC) | 9 860 | 59 % |
  | `S` (SUNAT) | 15 223 | 1 % |

- **Qué guarda:** servicio, estado (`1` éxito, `0` error), mensaje en texto libre (`de_status`), origen (`Postulacion`, `Proyectos`, `Mantenimiento`, `JOB`), fecha, usuario y convocatoria. También **el documento de la persona consultada (`nro_documento`) y la respuesta completa del proveedor (`data_desc`)**: nombres, fecha de nacimiento, correo, dirección y estado civil.
- **Quién lo usa:**
  - la pantalla de mantenimiento de `core.api` (`MantMapper`), que busca por servicio, estado y fechas;
  - el JOB `AlertaErroresCVDINAJob` de `sig.api`, que avisa cada día los errores de CV-DINA por convocatoria, con los usuarios afectados.

**Problemas del histórico de SmartSIG:**
- Guarda datos personales en cada consulta.
- No tiene un resultado tipado: «Investigador no encontrado» y «Connection refused» son igual `0`, así que no se distingue un «no encontrado» de una caída del proveedor.
- Muchos errores de RENIEC son fallas de la lectura de la respuesta en el propio código («Error inesperado: begin 0, end -1»), no del proveedor.
- Las consultas a DINA desde la postulación no guardan el usuario.
- Tres APIs escriben la misma tabla.

**Otras tablas:**
- `bytsscom_auditoria.aud_ws_*` y `aud_ws_error` están vacías;
- `bytsscom_bytsiaf.intf_log` es de SIAF (M07), no de los proveedores de M10.

Restricciones:
- sin datos personales (ley de protección de datos personales y `estandares-codigo.md` §4);
- M10 no debe volverse dueño de procesos;
- el registro no debe hacer más lenta ni hacer fallar la consulta;
- solo DML: el esquema lo crea el DBA (ADR-003).

## 2. Opciones Evaluadas

1. **Opción A (Elegida): métricas en Micrometer y OpenTelemetry, más una tabla de registro de consumo en el esquema `ssg_external`.**
   - Ventajas:
     - las métricas sirven para vigilar y alertar en tiempo real;
     - la tabla conserva el histórico para cuotas, costos y reportes, sin depender de cuánto tiempo guarde los datos la herramienta de observabilidad;
     - consultas exactas por proveedor, API y mes.
   - Desventajas: una tabla de crecimiento continuo, que necesita retención, y un esquema más que pedir al DBA.
2. **Opción B: solo métricas (Micrometer, Prometheus o CloudWatch).**
   - Ventajas: sin esquema ni tablas.
   - Desventajas: la retención depende de la herramienta y suele ser corta; los conteos son aproximados, y los reportes de varios meses no son confiables para contrastar cuotas.
3. **Opción C: que cada API dueña registre sus consultas en su propio esquema.**
   - Desventajas:
     - repite la misma tabla en varias APIs;
     - no hay una vista única por proveedor;
     - el que conoce el resultado real (`TIMEOUT`, `CIRCUIT_OPEN`, código del proveedor) es M10.

## 3. Decisión Tomada

### 3.1 Esquema y alcance

- **Esquema:** M10 tiene el esquema `ssg_external`, **solo** para el registro de consumo y su limpieza. Se pide con `/solicitud-dba` al crear M10.
- **Lo que no guarda:**
  - estado de procesos (Turnitin y similares siguen en la API dueña);
  - datos personales;
  - respuestas de los proveedores;
  - credenciales ni tokens. Los tokens van en memoria (ADR-004).
- **Sin outbox, inbox ni `idempotency_keys`:** M10 no publica eventos ni cambia estado de negocio. Si alguna vez publicara eventos, se piden esas tablas.

### 3.2 Registro de consumo (`ProviderCall`, tabla `provider_calls`)

**Una fila por cada intento de llamar a un proveedor**, incluidos los reintentos y los intentos que se rechazan sin llamar (circuito abierto, límite propio). Las respuestas servidas desde la caché no generan fila, porque no consumen al proveedor; se cuentan con una métrica.

| Campo | Contenido |
| :-- | :-- |
| `provider_call_id` | Identificador |
| `provider` | `enum` en inglés (`RENIEC`, `SUNAT`, `SUNARP`, `DINA`, `CV_DINA`, `RENACYT`, `SBS`, `TURNITIN`, `SCOPUS`, `ORCID`, `WEB_OF_SCIENCE`, `SIGA`) |
| `operation` | Operación del proveedor en inglés (`getPersonByDocument`, `getExchangeRate`) |
| `requesting_api` | API que pidió la consulta, deducida del `client_id` del token `client_credentials` con una tabla de equivalencias en `@ConfigurationProperties`. Nunca la envía el cliente en una cabecera |
| `correlation_id` | `X-Correlation-Id` de la petición |
| `outcome` | `enum`: `SUCCESS`, `NOT_FOUND`, `INVALID_REQUEST`, `PROVIDER_ERROR`, `TIMEOUT`, `CIRCUIT_OPEN`, `RATE_LIMITED`, `UNAUTHORIZED` (credenciales de M10 rechazadas por el proveedor) |
| `provider_http_status` | Código HTTP del proveedor, vacío si no hubo llamada |
| `attempt_number` | Número de intento (1 = primero; mayor que 1 = reintento) |
| `duration_ms` | Duración del intento |
| `called_at` | Fecha y hora (UTC) |

**No se guarda:**
- el documento, RUC, nombre ni correo consultado;
- los parámetros ni el cuerpo de la petición o de la respuesta;
- el usuario final.

Saber quién consultó a qué persona es otra necesidad: lleva datos personales y se decide en el tema de auditoría, en la API que pidió la consulta.

### 3.3 Escritura

- **El registro va después de la llamada al proveedor**, en una transacción propia y corta, separada de la respuesta. Lo hace un decorador del puerto de cada proveedor en `*-infrastructure`, no cada cliente por separado.
- **Si falla el registro** (base de datos caída o lenta): `log.warn` sin datos personales, la consulta responde normal y se cuenta la falla con una métrica. El registro tiene un *timeout* corto y su propio *bulkhead*, para no gastar los hilos ni las conexiones de las consultas.
- **La disponibilidad de M10 no depende de su base de datos:** la sonda `readiness` no incluye la base de datos.
- **Se acepta perder filas** cuando la base de datos está caída. Las métricas lo muestran.

### 3.4 Métricas (Micrometer y OpenTelemetry)

- Contador por `provider`, `operation`, `requesting_api` y `outcome`.
- Histograma de duración.
- Contador de respuestas desde la caché.
- Estado del *circuit breaker* (Resilience4j).
- Contador de fallas al registrar.

Sin etiquetas con datos personales ni de alta cardinalidad (nunca el `correlationId`).

### 3.5 Lectura resumida

- **Operación:** `GET /v1/provider-usage-summaries`, con filtros `provider`, `requestingApi`, `outcome`, `from` y `to`. Devuelve un conteo por proveedor, operación, API, resultado y mes, con la duración promedio y el percentil 95.
- **Quién la usa:**
  - M09 la consume por REST con `client_credentials`, para reportes y tableros;
  - un administrador puede consultarla con su scope (`smr-external-integrations/provider-usage-summaries:read`).
- **No se publica en el gateway** (ADR-022): M10 completa queda fuera. Si un administrador la consulta desde el frontend, lo hace a través de M09.
- **No se exponen filas individuales** por API: el detalle queda para soporte, en la base de datos.

### 3.6 Retención

- **Limpieza diaria** como tarea de nivel 1 (ADR-012), en lotes con `SKIP LOCKED`.
- **Plazo:** configurable en `@ConfigurationProperties`. Por defecto **13 meses**, para comparar cada mes con el del año anterior. Plazo por confirmar con PROCIENCIA.
- **Particionar por mes** queda como opción del DBA si el volumen lo exige.

### 3.7 Migración

`historico_consultas_servicio` **no se migra**:
- guarda el documento de la persona consultada y la respuesta completa del proveedor, que SMR no debe copiar;
- su resultado no se puede traducir con certeza a `ProviderCallOutcome`;
- con la retención de 13 meses, casi todo vencería poco después del corte.

La tabla queda para consulta en el archivo de SmartSIG (ADR-020), y `ssg_external` nace vacío.

### 3.8 Alertas con contexto de negocio

M10 no guarda ids de negocio (convocatoria, postulación ni proyecto), así que las alertas por convocatoria no salen de su registro:
- **La alerta diaria de errores de descarga de CV por convocatoria** (`AlertaErroresCVDINAJob` de SmartSIG) la hace **M02**. M02 recibe de M10 el resultado tipado de cada descarga y sabe a qué convocatoria y postulación corresponde.
- **Las alertas generales por proveedor** (tasa de errores, circuito abierto) salen de las métricas de M10 (§3.4).

## 4. Consecuencias y Reglas Derivadas

- **Positivas:**
  - histórico exacto de consumo por proveedor, API y mes, para contrastar cuotas y costos;
  - alertas en tiempo real por las métricas;
  - M10 sigue sin estado de procesos ni datos personales.
- **Riesgos / Compensaciones:**
  - es una tabla que crece con cada consulta: la retención es obligatoria;
  - las filas se pierden si la base de datos está caída (aceptado);
  - la equivalencia de `client_id` a API se mantiene en la configuración de M10;
  - el esquema es un objeto más que pedir y mantener con el DBA.
- **Reglas que cambian:**
  - `mapa-contextos.md`, fila M10: de «sin esquema propio» a «esquema `ssg_external` solo para el registro de consumo».
  - ADR-020: el esquema de M10 existe, pero no recibe datos de SmartSIG (`historico_consultas_servicio` queda en el archivo).
  - `glosario.md`: `ProviderCall`, `ProviderCallOutcome` y `ProviderUsageSummary`.
- **Verificación:**
  - **ArchUnit en M10:** los mappers solo tocan `ssg_external`; ningún mapper escribe datos de negocio de otro módulo.
  - **Prueba unitaria del decorador:**
    - registra un intento por cada llamada y cada reintento;
    - no registra los aciertos de la caché;
    - si falla el registro, no falla la consulta.
  - **Prueba de integración:** la fila no contiene el documento consultado ni la respuesta del proveedor.
  - **`*-contract-tests`:** `GET /v1/provider-usage-summaries` exige el scope y no devuelve filas individuales.
