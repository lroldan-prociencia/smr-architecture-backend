# ADR-014: Retención y limpieza de `inbox_events` y `outbox_events`

- **Estado:** Aceptado
- **Ajustado el 21/12/2026 (ADR-030 §5, punto 8):** se adoptan los estados del estándar del DBA (`FAILED` = falló y se reintenta; `DEAD` = agotó los reintentos), se agrega `audit_outbox` con la misma regla que `outbox_events` y el inbox se purga solo en `PROCESSED`. Las ventanas de 7 y 30 días no cambian.
- **Fecha:** 2026-12-09
- **Contexto / Módulo afectado:** Todas las APIs de SMR que publican o consumen eventos · `*-infrastructure` (mappers MyBatis y `scheduling/`), `*-bootstrap` (configuración)
- **Responsables:** Equipo Arquitectura Backend

## 1. Contexto y Problema

ADR-011 marca los registros del outbox (`outbox_events` y, desde ADR-030, `audit_outbox`) como `PUBLISHED` pero no los borra. ADR-010 registra en `inbox_events` cada `eventId` procesado para descartar duplicados. Sin una regla de retención, ambas tablas crecen sin límite y el sondeo y la consulta del inbox se vuelven más lentos.

El inbox no se puede limpiar en cualquier momento. Si se borra un `eventId` y el mismo mensaje vuelve a llegar, se procesa dos veces. Un duplicado puede llegar:

- **En minutos:** el relay republica un lote tras una caída antes del commit (ADR-011).
- **En horas o días:** se reprocesa un registro `DEAD` del outbox, que pudo haberse entregado aunque no se confirmara.
- **En días:** se reprocesa a mano un mensaje de una DLQ (ADR-010).

Restricciones:

- Solo DML (ADR-003). El backend borra filas; no particiona tablas ni ejecuta `TRUNCATE`.
- La limpieza corre con varias instancias y sigue ADR-012.
- Cada API es dueña de sus tablas y fija sus valores; no hay un proceso central.

## 2. Opciones Evaluadas

1. **Borrado periódico en lotes por antigüedad, con ventanas por estado (Elegida).**
   - Ventajas: solo DML, simple, configurable por API y compatible con varias instancias (`SKIP LOCKED`).
   - Desventajas: el borrado masivo genera trabajo de `VACUUM` en PostgreSQL; hay que hacerlo en lotes y fuera del horario pico.
2. **Particionar las tablas por fecha y eliminar particiones completas.**
   - Ventajas: borrar es instantáneo y no fragmenta la tabla.
   - Desventajas: crear y quitar particiones es DDL, así que la limpieza pasa a ser una operación del DBA.
   - No se adopta por defecto. Queda como alternativa que el DBA puede proponer si el volumen de una API lo justifica.
3. **Mover a una tabla de archivo antes de borrar.**
   - Descartada: ni el outbox ni el inbox son un registro de auditoría de negocio. La trazabilidad ya queda en los logs y las trazas con `eventId` y `correlationId`.
4. **No borrar nunca.**
   - Descartada: degrada el relay y el inbox con el tiempo.

## 3. Decisión Tomada

Cada API limpia sus tablas con una **tarea programada de nivel 1** (ADR-012): corre en todas las instancias, borra en lotes con `FOR UPDATE SKIP LOCKED` y se ejecuta fuera del horario pico.

### 3.1 Ventanas de retención

Los valores iniciales se ajustan por API con `@ConfigurationProperties` validados.

| Tabla y estado | Retención inicial | Regla |
| :------------- | :---------------- | :---- |
| `outbox_events` y `audit_outbox` en `PUBLISHED` | 7 días desde `published_at` | Margen para diagnosticar entregas recientes. El `payload` solo lleva `public_id` y códigos, y lo que protege contra duplicados es el inbox del consumidor |
| `outbox_events` y `audit_outbox` en `PENDING` | No se borra | Todavía no se publicó |
| `outbox_events` y `audit_outbox` en `FAILED` | No se borra | Falló y el relay lo reintenta (ADR-011) |
| `outbox_events` y `audit_outbox` en `DEAD` | No se borra | Agotó los reintentos; se resuelve con el procedimiento operativo de ADR-011 y luego sigue la regla de `PUBLISHED` |
| `inbox_events` en `PROCESSED` | 30 días desde `processed_at` | Debe cubrir la ventana de reproceso (§3.2) |
| `inbox_events` en `RECEIVED` o `FAILED` | No se borra | Todavía no se procesó, o falló y se revisa |
| `idempotency_keys` | Al vencer `expires_at` (ADR-009; 7 días por defecto en el estándar del DBA) | Se limpia en la misma tarea |

Los comentarios de las tablas del estándar del DBA (ADR-030) describen la purga, pero quien borra es esta tarea: manda el valor configurado en cada API.

### 3.2 Regla de seguridad del inbox

La retención del inbox de un consumidor debe ser **mayor que el tiempo máximo en que un mensaje ya procesado puede volver a llegar**. Por eso:

- **DLQ:** un mensaje de la DLQ solo se reprocesa dentro de la ventana de retención del inbox del consumidor (30 días por defecto). Pasado ese plazo, se analiza caso por caso antes de reprocesarlo, porque el inbox ya no protege contra el duplicado.
- **Outbox:** lo mismo rige para los registros `DEAD` que se devuelven a `PENDING`.
- **Al bajar la retención:** quien acorte la retención del inbox de una API debe confirmar primero que su procedimiento de reproceso de DLQ cabe en la nueva ventana.

### 3.3 Contenido mínimo

Especificación para el DBA:

- **`inbox_events`:**
  - guarda el `eventId`, el `eventType`, el estado (`RECEIVED`, `PROCESSED`, `FAILED`) y el momento de procesamiento;
  - no guarda el cuerpo del mensaje, así que no retiene datos que no necesita;
  - `eventId` es único por consumidor;
  - tiene un índice parcial por `processed_at` de los `PROCESSED` para la limpieza.
- **`outbox_events` y `audit_outbox`:** además del índice parcial de `PENDING` y `FAILED` (ADR-011), necesitan uno parcial por `published_at` de los `PUBLISHED` para borrar los publicados. El estándar v1.0.0 del DBA ya lo tiene en `audit_outbox`; falta en `outbox_events` y en `inbox_events` (pedido en ADR-030 §5, punto 8).

### 3.4 Ejecución de la limpieza

- **Lotes:** lotes acotados (valor inicial: 1 000 filas), cada uno en una transacción corta, repetidos hasta no encontrar más filas vencidas o agotar el tiempo máximo de la ejecución.
- **Horario:** un horario fijo diario fuera de las horas pico, por ejemplo de madrugada. Nunca durante la última hora antes de un cierre de convocatoria.
- **Registro:** un `log.info` con las filas borradas por tabla, y métricas de filas borradas, duración y tamaño de cada tabla.
- **Particionado:** si una API supera el volumen que este borrado maneja bien, se pide al DBA con `/solicitud-dba` que evalúe particionar la tabla. En ese caso, la limpieza de esa tabla pasa al DBA y este ADR se actualiza para esa API.

### 3.5 Ubicación en la arquitectura hexagonal

- **`*-infrastructure/scheduling/`:** disparador `@Scheduled` de la limpieza.
- **`*-infrastructure/messaging/`** y persistencia: mappers MyBatis con los `DELETE` por lote (`#{...}`, sin SQL dinámico concatenado).
- **`*-application`:** no interviene, porque es mantenimiento técnico, no negocio. El disparador puede llamar directamente al adaptador de limpieza.
- **`*-bootstrap`:** propiedades de retención, tamaño de lote y horario, más la activación por instancia.

## 4. Consecuencias y Reglas Derivadas

- **Positivas:**
  - las tablas técnicas mantienen un tamaño estable;
  - el relay y el inbox conservan su rendimiento;
  - la ventana de protección contra duplicados queda explícita y ligada al reproceso de DLQ.
- **Riesgos / Compensaciones:**
  - el borrado en lotes genera trabajo de `VACUUM`; el DBA debe vigilar el *autovacuum* de estas tablas;
  - reprocesar una DLQ fuera de la ventana del inbox puede duplicar efectos, así que el procedimiento operativo debe comprobar la antigüedad del mensaje;
  - los registros `DEAD` sin resolver se acumulan, por lo que ADR-011 exige alerta sobre ellos.
- **Verificación:**
  - **Pruebas del adaptador de limpieza:** una por regla.
    - Borra `PUBLISHED` vencidos (en `outbox_events` y en `audit_outbox`).
    - Conserva `PENDING`.
    - Conserva `FAILED`.
    - Conserva `DEAD`.
    - Borra inbox `PROCESSED` vencido.
    - Conserva inbox dentro de la ventana.
    - Conserva inbox `RECEIVED` y `FAILED`.
  - **Prueba de integración con PostgreSQL real:** dos limpiezas concurrentes no fallan ni se bloquean entre sí.
  - **Validación de configuración:** la retención del inbox no puede ser menor que la retención mínima configurada (`@Validated`).
  - **Regla:** `.claude/rules/patrones-distribuidos-datos.md` (§3) apunta a este ADR.
