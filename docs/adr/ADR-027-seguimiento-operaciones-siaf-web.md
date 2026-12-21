# ADR-027: Seguimiento y registro de operaciones con SIAF Web en M07

- **Estado:** Propuesto (registrado tras las reuniones de auditoría del 16/12/2026; requiere aprobación del Tech Lead; al aceptarse, ajusta ADR-023). Incluye lo observado en producción y reportado al MEF el 15/12/2026 (§1.2)
- **Fecha:** 2026-12-16
- **Contexto / Módulo afectado:** `siaf-integration` (M07): `*-domain` (transmisión y sus estados), `*-application` (envío y seguimiento de la aprobación), `*-infrastructure` (cliente de SIAF Web, persistencia, métricas), `*-api` (consultas) y `*-bootstrap`. Consumidores: `expenditure-execution` (M06), por eventos, y el servicio de auditoría (ADR-026 §3.8), por la lectura resumida.
- **Responsables:** Equipo Arquitectura Backend

## 1. Contexto y Problema

ADR-023 registra cada consulta a un proveedor externo, pero solo la de los que pasan por M10. **SIAF Web no pasa por M10:** M07 lo llama directamente, porque el token del registrador no puede salir de M07 (ADR-019). Hoy no hay ninguna decisión sobre cómo medir y revisar el intercambio con SIAF Web: si un registro se recibió, si el MEF lo aprobó o lo rechazó, con qué código y cuánto tardó.

### 1.1 Cómo responde SIAF Web

Fuente: `D:\SIAF\Analisis_Integracion_SIAF-MEF.md` (§6.3 y §12) y los contratos `siaf-*.yaml`.

**El registro y la aprobación son dos momentos distintos.**

1. **Registro (respuesta inmediata).** La respuesta solo dice si el MEF **recibió** el registro:

   | Respuesta | Significado | Tratamiento |
   | :-- | :-- | :-- |
   | `201` (`codigoMensaje: "0000"`, «Registrado») | Recibido; **todavía no aprobado**. Devuelve certificado, expediente, secuencia o correlativo | Guardar las claves y esperar la aprobación |
   | `400` | Error de formato o de campos (el devengado devuelve `errores[]` con `campo` y `mensaje`) | Corregir; no reintentar |
   | `401` | Token vencido o inválido | Un solo reintento con token nuevo; si es el del registrador, `REAUTHORIZATION_REQUIRED` (ADR-019) |
   | `404` | Recurso no encontrado | Revisar año, certificado, expediente y secuencia |
   | `409` | Error de negocio `{ "codigo", "mensaje" }` | Mostrar al usuario; no reintentar |
   | `500` | Error del MEF | Reintentar más tarde |

2. **Aprobación (posterior, por consulta).** Para el CCP y el compromiso anual, el resultado no llega en la respuesta del registro: pasa por validaciones internas del MEF que pueden tardar horas o días.
   - Se consulta con `GET /certificaciones-siga?anio={anio}&certificado={certificado}`, que devuelve **todas las secuencias del certificado**: la del certificado y las de sus compromisos anuales.
   - `codigoMensaje: "0"` y `estadoRegistro: "A"` significan aprobado. Otro `codigoMensaje` significa rechazado, con el motivo en `mensaje` (por ejemplo, «SECUENCIA DE COMPROMISO ANUAL NO AUTORIZADO»).
   - Si la secuencia no figura o no tiene resultado, hay que volver a consultar.
   - **La consulta confirma lo que entrega:** cada resultado se devuelve una sola vez, y en producción hay resultados que nunca se devuelven (§1.2).
   - El compromiso mensual y el devengado se consultan por `GET /compromisos|devengados/{anio}/{expediente}/{secuencia}`, que devuelve sus `modificaciones` con `estadoRegistro`. Su `201` no trae `estadoRegistro`: solo `expediente`, `secuencia` y `correlativo` en el compromiso mensual, y solo `secuencia` en el devengado.

**Los códigos de negocio son distintos en cada servicio.** El `1013` es «el clasificador no existe» en el CCP y «no se puede registrar una fecha posterior al año actual» en el compromiso anual. El documento trae el catálogo del CCP (1011 a 1020) y del compromiso anual (1003 a 1017), pero no el del compromiso mensual ni el del devengado.

**El giro todavía no está disponible** (§10 del análisis): el MEF no ha entregado su contrato OpenAPI, su colección Postman ni su catálogo de códigos. Esta decisión lo cubre cuando llegue, con el mismo diseño (§3.1).

### 1.2 Cómo lo hace hoy SmartSIG

Verificado en `siaf.api` (`SiafWebService`, `job/InterfazWeb`, `SiafApplication`):

- **Un job Quartz (`InterfazWeb`) cada 3 minutos** (`180000` ms) envía los CCP y CA pendientes y consulta las respuestas de todos los certificados pendientes, con un token de la cuenta de sistema (`getAccessTokenAuthorizationLocal`).
- Guarda el resultado en `siafweb_cab` (`siafweb_respuesta` `A`/`R`, `estado_respuesta` `P` hasta notificar) y luego avisa al BPM.
- **El intervalo es fijo:** consulta igual un certificado enviado hace 3 minutos que uno enviado hace 3 días.
- **Cada respuesta se entrega una sola vez.** El código lo dice: «El servicio "confirma" lo que devuelve: cada resultado se entrega UNA sola vez», y por eso escribe el cuerpo completo en el log antes de interpretarlo. El contrato la describe como «Confirma y retorna». **Está comprobado en producción:** el 25/11/2026, la consulta del certificado 00211 devolvió sus 16 secuencias y, menos de 200 ms después, la misma consulta respondió `200 []`.
- **Hay resultados que nunca se entregan** (reporte de incidencia enviado al MEF el 15/12/2026, `D:\SIAF\Reporte_MEF_certificaciones-siga_2026-12-15.pdf`). En cuatro casos (25/11, 10/12 y 15/12/2026), cuando el servicio entregó el resultado de un certificado, los demás certificados pendientes siguieron respondiendo `200 []` de forma indefinida, aunque en el SIAF web figuran aprobados. La hipótesis es que la confirmación de un certificado marca también como entregados los de otros certificados de la unidad ejecutora. Solo un servidor de PROCIENCIA consume SIAF Web en producción, así que no fue otro sistema.
- **La aprobación parece inmediata:** la fecha de proceso del SIAF coincide con la hora del `201`, con un segundo de diferencia como máximo. Aun así, un resultado entregado tardó hasta 3 h 39 min en aparecer en la consulta.
- **Las respuestas que no coinciden se pierden.** Si un elemento no coincide con ningún registro pendiente, o coincide con más de uno, solo se escribe un `warn` o un `error` en el log y se descarta. Si el MEF ya lo había «confirmado», no hay forma de recuperarlo.
- **No hay medición:** no se sabe cuánto tarda el MEF en aprobar, cuántos registros rechaza ni por qué código. ADR-021 §1 ya registra otro problema: si falla el aviso al BPM, el proceso espera para siempre.

### 1.3 Restricciones

- El token del registrador no sale de M07; las consultas usan la cuenta de sistema (ADR-019 §3.5).
- Las secuencias con SIAF son sagas con estado en M06; M07 envía y publica el resultado (ADR-021).
- Solo DML; las tablas las crea el DBA (ADR-003).
- Tareas programadas en dos niveles, sin Quartz (ADR-012).
- Eventos sin datos personales (ADR-013).
- El registro de llamadas no debe hacer fallar ni frenar el envío (como ADR-023).

## 2. Opciones Evaluadas

1. **Opción A (Elegida): M07 lleva el estado de cada transmisión, guarda cada respuesta del MEF y registra cada llamada en su propio esquema, con el mismo diseño que ADR-023.**
   - Ventajas:
     - el que conoce el resultado real (HTTP, código del MEF, aprobación) es M07;
     - el token no sale de M07;
     - se mide tanto el registro como la aprobación, y el tiempo entre ambos;
     - ninguna respuesta del MEF se pierde.
   - Desventajas: tres tablas más en `ssg_siaf` y una tarea programada que mantener.
2. **Opción B: pasar las llamadas a SIAF Web por M10 para que queden en `provider_calls`.**
   - Desventaja que la descarta: M10 tendría que recibir el token del registrador, contra ADR-019. Además, M10 no guarda estado de procesos, y la aprobación posterior es un proceso.
3. **Opción C: solo métricas y logs, como SmartSIG.**
   - Desventajas: la retención depende de la herramienta, los conteos son aproximados y una respuesta que no coincide queda solo en un log.
4. **Opción D: registrar las llamadas a SIAF en `ssg_audit` (ADR-026).**
   - Desventaja: mezcla datos operativos con la auditoría legal, que tiene otro plazo, otro rol de lectura y otro propósito. La auditoría sí registra quién pidió cada operación (§3.6).

## 3. Decisión Tomada

### 3.1 Transmisión a SIAF Web (`SiafTransmission`, tabla `siaf_transmissions`)

Una transmisión es **un registro enviado a SIAF Web**: un CCP, un compromiso anual, un compromiso mensual o un devengado, o una de sus ampliaciones, rebajas o anulaciones. La crea M07 al recibir la tarea de M06 (`smr.siaf-integration.tasks`).

| Campo | Contenido |
| :-- | :-- |
| `siaf_transmission_id` | Identificador |
| `siaf_service` | `enum` `SiafService`: `CERTIFICATION`, `ANNUAL_COMMITMENT`, `MONTHLY_COMMITMENT`, `ACCRUAL`. `PAYMENT` (giro) se agrega cuando el MEF entregue su contrato (§5). `META` y `COMMON` existen solo para las lecturas de §3.4 |
| `operation_type` | `enum`: `REGISTRATION`, `INCREASE`, `DECREASE`, `CANCELLATION`, `MODIFICATION` |
| `source_reference` | Id opaco de la operación de M06 que la originó |
| `fiscal_year`, `certificate_number`, `record_number`, `sequence`, `correlative` | Claves que devuelve el MEF |
| `status` | Ver ciclo de vida |
| `mef_code`, `mef_message` | Código y motivo del MEF (del `409`, del `400` o del rechazo en la aprobación) |
| `submitted_at`, `received_at`, `resolved_at` | Envío, recepción (`201`) y resultado final |
| `resolution_source` | `enum`: `QUERY` (consulta a SIAF Web) o `MANUAL` (verificado en el SIAF web por un usuario, §3.3.1) |
| `next_check_at`, `check_count` | Próxima consulta de aprobación y número de consultas hechas |
| `version` | Bloqueo optimista (ADR-008) |

**Ciclo de vida:**

```
PENDING ──► RECEIVED ──► APPROVED   (por consulta o resolución manual)
   │            └──────► REJECTED   (por consulta o resolución manual)
   ├──► SUBMISSION_FAILED        (400 o 409: el MEF no lo recibió)
   └──► REAUTHORIZATION_REQUIRED (token del registrador vencido, 401 o 403; ADR-019)
```

- `RECEIVED` equivale a `SENT` en el agregado de M06 (ADR-021 §4).
- `SUBMISSION_FAILED` y `REJECTED` son distintos: el primero nunca entró al MEF y se corrige el dato; el segundo entró y el MEF lo rechazó después.
- Un `500` o un *timeout* no cambian el estado: la tarea se reintenta con backoff (ADR-010). Si se agotan los reintentos, va a la DLQ y queda como falla de procesamiento: log y alarma en CloudWatch (ADR-026 §3.7), no en `ssg_audit`.
- **Cada cambio de estado publica su evento por el outbox**, en la misma transacción: `siaf-transmission.received.v1`, `.approved.v1`, `.rejected.v1`, `.submission-failed.v1`, `.reauthorization-required.v1` y `.overdue.v1` (§3.3). Llevan `siafService`, `operationType`, `sourceReference`, las claves del MEF y, si corresponde, `mefCode` y `mefMessage`. Los mensajes del MEF son textos del sistema, sin datos personales.
- Los datos de la respuesta del registro que se necesitan para seguir (secuencia, correlativo, `montoMN`) se guardan en la transmisión. La respuesta completa no se guarda.
- **`SiafTransmission` es un agregado auditado obligatorio de M07** (operaciones con dinero; ADR-026 §3.6): cada cambio de estado, incluidas la conciliación y la resolución manual, queda como `DATA_CHANGE` con el usuario que lo hizo.

### 3.2 Respuestas de aprobación (`siaf_approval_responses`)

- **Cada elemento que devuelve la consulta se guarda tal como llegó**, en la misma transacción que actualiza las transmisiones: `fiscal_year`, `certificate_number`, `sequence`, `correlative`, `codigo_mensaje`, `mensaje`, `estado_registro`, `monto_mn`, `received_at` y `match_status`.
- `match_status` (`enum`):
  - `MATCHED`: coincidió con una transmisión `RECEIVED`, que pasa a `APPROVED` o `REJECTED`;
  - `ALREADY_RESOLVED`: coincidió con una transmisión ya resuelta (repetición; no cambia nada);
  - `NO_RESULT`: la secuencia todavía no tiene resultado;
  - `UNMATCHED`: no coincide con ninguna transmisión;
  - `AMBIGUOUS`: coincide con más de una;
  - `CONFLICTING`: coincide con una transmisión resuelta a mano con otro resultado (por ejemplo, registrada como aprobada y el MEF la devuelve rechazada). No cambia la transmisión: dispara una alarma y queda para revisión de Presupuesto.
- **Los `UNMATCHED`, `AMBIGUOUS` y `CONFLICTING` no se descartan:** quedan para conciliación manual, se cuentan con una métrica y disparan una alarma (§3.5). La conciliación la hace un usuario de Presupuesto con un comando de M07 que asocia la respuesta con una transmisión y queda en la auditoría (`DATA_CHANGE` de `SiafTransmission`, ADR-026).
- **Si la transacción falla después de la consulta**, la respuesta se pierde, porque el MEF la entrega una sola vez (§1.2). Como última defensa, el adaptador escribe el cuerpo de la consulta en el log antes de interpretarlo, como SmartSIG. Estas respuestas tienen claves y montos, pero no datos personales. La consulta tiene un *timeout* corto, y la transacción que guarda se abre solo después de recibir la respuesta, para no mantener conexiones abiertas durante la llamada.

### 3.3 Consulta de aprobación: tarea programada con intervalo creciente

- **Tarea de nivel 2** (ADR-012, ShedLock): **una sola instancia de M07 consulta a la vez**, y lo hace de una consulta en una; reemplaza al job `InterfazWeb`.
  - No puede ser de nivel 1: si la confirmación de un certificado marca como entregados los de otros (§1.2), dos consultas en paralelo pueden «gastar» resultados de otros certificados. Se revisa cuando el MEF responda (§5).
  - Cada ciclo toma las transmisiones `RECEIVED` con `next_check_at` vencido, en orden de `received_at`.
  - Las agrupa por año y certificado, y hace **una sola consulta por certificado**, porque `certificaciones-siga` devuelve todas sus secuencias.
  - El compromiso mensual y el devengado se consultan por expediente y secuencia.
- **Cuenta de sistema** para todas las consultas (ADR-019 §3.5), con su token en memoria.
- **Intervalo creciente** según el tiempo transcurrido desde `received_at`. Valores por defecto en `@ConfigurationProperties`, por confirmar con Presupuesto:

  | Tiempo desde la recepción | Intervalo |
  | :-- | :-- |
  | Primera hora | 3 minutos (igual que SmartSIG) |
  | Hasta 24 horas | 15 minutos |
  | Más de 24 horas | 1 hora |

- **Plazo máximo de espera** (por defecto 4 horas, por confirmar con Presupuesto): la transmisión sigue `RECEIVED` y se sigue consultando, pero M07 publica `siaf-transmission.overdue.v1`. M06 lo usa para crear una tarea de revisión, como exige ADR-021 para toda espera externa. Es corto porque la aprobación parece inmediata (§1.2): un resultado que no llega en horas probablemente no llegará, y la revisión se resuelve con §3.3.1.
- **Si SIAF Web no responde o el circuito está abierto,** la tarea no cambia `next_check_at` y vuelve a intentar en el siguiente ciclo.
- **Compromiso mensual y devengado:** su `201` no trae `estadoRegistro` (§1.1), así que siempre se hace una primera consulta por `GET` en el ciclo siguiente a la recepción, y se lee el `estadoRegistro` de sus `modificaciones`. Si el MEF confirma que no tienen aprobación posterior (§5), quedan resueltos en esa primera consulta.

#### 3.3.1 Resolución manual

Mientras el MEF no corrija la consulta, hay resultados que no se van a entregar (§1.2). Por eso una transmisión `RECEIVED` también se puede resolver verificándola en el SIAF web:

- **Una por una:** un usuario de Presupuesto registra el resultado (`APPROVED` o `REJECTED`, con el motivo si es rechazo) con `POST /v1/siaf-transmissions/{id}/manual-resolutions`. Scope `smr-siaf-integration/siaf-transmissions:resolve`.
- **Con el reporte del SIAF:** el usuario sube el reporte «Certificaciones y compromiso anual» que descarga del SIAF web (Módulo Administrativo, Excel). M07 lo lee, lo cruza por año, certificado, secuencia y correlativo con las transmisiones `RECEIVED` y muestra la propuesta: las que coinciden, con su estado en el SIAF, y las filas que no coinciden. **El usuario confirma** antes de que se resuelvan. El archivo se guarda en M11 (ADR-028).
- La resolución manual publica los mismos eventos que la consulta (`approved.v1` o `rejected.v1`), deja `resolution_source = MANUAL` y queda en la auditoría (§3.1).
- Si después la consulta devuelve el resultado de una transmisión ya resuelta a mano, se guarda como `ALREADY_RESOLVED` si coincide, o como `CONFLICTING` si no (§3.2).

### 3.4 Registro de llamadas (`siaf_calls`)

Igual que `provider_calls` de ADR-023: **una fila por intento de llamada a SIAF Web**, incluidos reintentos, circuito abierto y token vencido.

| Campo | Contenido |
| :-- | :-- |
| `siaf_call_id`, `called_at`, `duration_ms` | Identificador, fecha (UTC) y duración |
| `call_phase` | `enum`: `SUBMISSION`, `APPROVAL_CHECK`, `READ` (metas, PIM, PCA, listas), `TOKEN_REQUEST` |
| `siaf_service` | `SiafService` (§3.1): el servicio de la transmisión, o `META` y `COMMON` en las lecturas |
| `operation` | Operación llamada en inglés (`registerCertification`, `listCertificationApprovals`, `getMonthlyCommitment`) |
| `siaf_transmission_id` | Transmisión, si la llamada es de un envío o de su aprobación |
| `attempt_number` | Número de intento |
| `outcome` | Mismo `enum` de ADR-023: `SUCCESS`, `NOT_FOUND`, `INVALID_REQUEST`, `PROVIDER_ERROR`, `TIMEOUT`, `CIRCUIT_OPEN`, `RATE_LIMITED`, `UNAUTHORIZED` |
| `http_status` | Código HTTP del MEF, vacío si no hubo llamada |
| `mef_code` | Código de negocio del MEF, si vino |
| `requesting_api`, `correlation_id` | API que originó la llamada (M05 o M06; vacío en las consultas de la tarea programada) y correlación |

- **No se guarda:** el token, el usuario ni la contraseña del registrador, ni los cuerpos de la petición y la respuesta (los giros y devengados llevan datos de proveedores y beneficiarios), ni el usuario final.
- **Escritura:** un decorador del puerto `SiafWebClient` en `*-infrastructure`, en transacción propia y corta, después de la llamada, con *timeout* y *bulkhead* propios. Si falla: `log.warn` y la operación sigue. La fila queda aunque el negocio haga *rollback*.
- **Pedido del token del registrador (`TOKEN_REQUEST`):** se registra el resultado, nunca las credenciales ni la respuesta (ADR-019 §3.4).

### 3.5 Catálogo de códigos del MEF y métricas

- **Catálogo con clave (servicio, código)** en la tabla `siaf_error_codes` de `ssg_siaf`: `siaf_service`, `mef_code`, mensaje y categoría (`enum`: `DATA` para datos mal enviados, `CONFIGURATION` para equivalencias como la de clasificadores, `STATE` para el estado del certificado o del saldo, `PLATFORM` para la unidad ejecutora sin uso web). La carga inicial sale de §12 del análisis de integración, mediante la especificación al DBA.
- **Un código que no está en el catálogo** se guarda igual, con categoría vacía, y se cuenta en una métrica para agregarlo.
- **Métricas Micrometer**, sin etiquetas de alta cardinalidad (nunca la transmisión ni el `correlationId`):
  - llamadas por `call_phase`, `siaf_service`, `outcome` y código HTTP, con su duración;
  - transmisiones por servicio y estado final, y rechazos por `mef_code`;
  - **tiempo hasta la aprobación** (`resolved_at − received_at`) como histograma por servicio;
  - transmisiones `RECEIVED` pendientes y la más antigua;
  - respuestas `UNMATCHED`, `AMBIGUOUS` y `CONFLICTING`;
  - transmisiones resueltas a mano, por servicio (si crecen, el servicio del MEF sigue fallando);
  - fallas al escribir `siaf_calls`.
- **Alarmas** en CloudWatch con aviso por correo vía SNS, configuradas por infraestructura y sin SDK de AWS en el código:
  - SIAF Web no responde o el circuito está abierto más de N minutos;
  - la tasa de `409` o de rechazos supera el umbral;
  - hay respuestas `UNMATCHED`, `AMBIGUOUS` o `CONFLICTING`;
  - hay transmisiones vencidas (§3.3);
  - falla el pedido de token de la cuenta de sistema.

### 3.6 Consultas

- **`GET /v1/siaf-transmissions`** y **`GET /v1/siaf-transmissions/{id}`**, con filtros por servicio, estado, año, certificado y fechas. El detalle incluye los intentos (`siaf_calls`) y las respuestas de aprobación. Es para que Presupuesto vea por qué se rechazó un registro y cuánto lleva esperando. Scope `smr-siaf-integration/siaf-transmissions:read`; se publica en el gateway (ADR-022).
- **`POST /v1/siaf-transmissions/{id}/manual-resolutions`** y la carga del reporte del SIAF (§3.3.1), para Presupuesto, con el scope `smr-siaf-integration/siaf-transmissions:resolve`; se publican en el gateway.
- **`GET /v1/siaf-transmission-summaries`**: por mes, servicio y estado final, con el conteo, el tiempo hasta la aprobación (promedio, p90 y máximo) y los códigos del MEF más frecuentes.
- **`GET /v1/provider-usage-summaries`**, con **el mismo contrato que M10** (ADR-023 §3.5), calculado desde `siaf_calls`. Así M0 (`audit-monitoring`) muestra en su ventana de monitoreo el consumo de todos los proveedores, SIAF Web incluido (ADR-026 §3.8). Marcada `x-smr-internal`; M0 la lee con el scope `smr-siaf-integration/provider-usage-summaries:read` (ADR-026 §3.9).
- **Relación con la auditoría (ADR-026):** quién pidió cada operación y qué cambió queda en `ssg_audit` (acción de M06 y comando de conciliación de M07). Se cruza con la transmisión por `sourceReference` y `correlationId`; `siaf_calls` no repite el usuario.

### 3.7 Retención

- `siaf_transmissions` y `siaf_approval_responses` son datos de negocio de operaciones financieras: **no se limpian**. El plazo de archivo se define con PROCIENCIA y las normas de control.
- `siaf_calls`: limpieza diaria de nivel 1 en lotes con `SKIP LOCKED`, **13 meses** por defecto como ADR-023, por confirmar.

### 3.8 Migración

`siafweb_cab` y `bytsscom_bytsiaf.intf_log` no se migran como transmisiones de SMR: SmartSIG queda archivado (ADR-020).

**En el corte, un solo consumidor de `certificaciones-siga`.** Como la consulta confirma lo que entrega (§1.2), SmartSIG y SMR no pueden consultar a la vez: uno podría «gastar» los resultados del otro. Por eso:
- antes del corte se apaga el job `InterfazWeb` de SmartSIG;
- los CCP y CA que sigan pendientes de respuesta en SmartSIG se resuelven allí a mano, verificándolos en el SIAF web, antes de que M07 empiece a consultar;
- los ambientes de prueba de SMR usan el ambiente de pruebas de SIAF Web, nunca producción.

## 4. Consecuencias y Reglas Derivadas

- **Positivas:**
  - se mide por separado el registro (¿lo recibió el MEF?) y la aprobación (¿lo aprobó?), y el tiempo entre ambos, que hoy nadie mide;
  - ninguna respuesta del MEF se pierde, aunque no coincida;
  - el intervalo creciente reduce las consultas de los registros que demoran días;
  - una espera larga crea una tarea de revisión en lugar de quedar olvidada;
  - el consumo de SIAF Web aparece en la misma vista que el de los proveedores de M10.
- **Riesgos / Compensaciones:**
  - el MEF entrega cada respuesta una sola vez: si la transacción falla después de consultarla, la respuesta solo queda en el log y se concilia a mano (§3.2);
  - **mientras el MEF no corrija la consulta, parte de las transmisiones se resolverán a mano** (§3.3.1): es trabajo de Presupuesto, que la métrica de resoluciones manuales hace visible;
  - una sola instancia consulta a la vez (§3.3): es más lento con muchos certificados pendientes, a cambio de no gastar resultados ajenos;
  - el catálogo de códigos del compromiso mensual y del devengado todavía no existe;
  - más tablas en `ssg_siaf` y una tarea programada que vigilar;
  - el plazo máximo de espera mal calibrado generaría tareas de revisión de más o de menos;
  - el giro no se puede implementar hasta que el MEF entregue su contrato.
- **Reglas que cambian (al aceptarse):**
  - `glosario.md` §1.5: `SiafTransmission`, `SiafTransmissionStatus`, `SiafService`, `SiafApprovalResponse`, `SiafCall`.
  - El catálogo de lo auditado de M07 incluye `SiafTransmission` como obligatorio (ADR-026 §3.6).
  - `mapa-contextos.md`, fila M07: seguimiento de la aprobación, registro de llamadas y lecturas resumidas para M0 (`audit-monitoring`).
  - ADR-023: queda claro que SIAF Web no está en `provider_calls`, sino en `siaf_calls` con el mismo resultado tipado y la misma lectura resumida.
  - `/solicitud-dba` para `siaf_transmissions`, `siaf_approval_responses`, `siaf_calls` y `siaf_error_codes` al crear M07.
- **Verificación:**
  - **Prueba unitaria del dominio:** cada transición permitida del ciclo de vida y el rechazo de las no permitidas, una regla por prueba.
  - **Prueba unitaria del decorador:** un intento por llamada y por reintento; si falla el registro, el envío sigue.
  - **Prueba de integración de la consulta de aprobación** (con un doble de SIAF Web):
    - una sola consulta por certificado aunque tenga varias transmisiones pendientes;
    - aprobado, rechazado y sin resultado se tratan según §3.2;
    - una respuesta que no coincide queda como `UNMATCHED`, no se descarta;
    - el intervalo crece según el tiempo transcurrido;
    - una transmisión resuelta a mano que la consulta devuelve con otro resultado queda como `CONFLICTING` y no cambia;
    - con dos instancias, solo una consulta (ShedLock).
  - **Prueba de integración de la resolución manual:** publica el mismo evento que la consulta y deja `resolution_source = MANUAL`; con el reporte del SIAF, nada se resuelve sin la confirmación del usuario.
  - **Prueba de integración del compromiso mensual:** después del `201`, la primera consulta por `GET` lee el `estadoRegistro` de sus `modificaciones`.
  - **Prueba de integración:** `siaf_calls` no contiene el token, el usuario ni los cuerpos.
  - **ArchUnit:** solo el adaptador de `SiafWebClient` llama a SIAF Web.
  - **`*-contract-tests`:** `GET /v1/provider-usage-summaries` cumple el mismo contrato que M10.

## 5. Pendientes

- Aprobación del Tech Lead y, al aceptarse, las reglas de §4.
- **Con el MEF:**
  - las cinco solicitudes del reporte del 15/12/2026: por qué `certificaciones-siga` no devuelve resultados aprobados; si la marca de «entregado» alcanza solo al certificado consultado o a toda la unidad ejecutora; cómo obtener un resultado ya confirmado o no entregado (por ejemplo, una consulta por certificado, secuencia y correlativo que no confirme); si hay un orden o un parámetro para consultar varios certificados; y si la fecha de proceso del reporte del SIAF es la hora de aprobación. Según la respuesta, la tarea puede volver al nivel 1 (§3.3) y la resolución manual quedar solo como respaldo;
  - si el compromiso mensual y el devengado pasan por una aprobación posterior o quedan resueltos al registrarse;
  - el catálogo de códigos de negocio del compromiso mensual y del devengado;
  - el contrato OpenAPI, la colección Postman y el catálogo de códigos del giro.
- **Con Presupuesto:** los intervalos de consulta y el plazo máximo de espera.
- **Con PROCIENCIA:** la retención de `siaf_calls` (13 meses, junto con la de `provider_calls` de ADR-023) y el plazo de archivo de las transmisiones.
- **En el corte:** coordinar el apagado de `InterfazWeb` y la resolución manual de los pendientes de SmartSIG (§3.8).
