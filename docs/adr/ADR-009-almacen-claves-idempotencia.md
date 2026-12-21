# ADR-009: Almacén de claves de idempotencia en una tabla por esquema de API

- **Estado:** Aceptado
- **Fecha:** 2026-12-09
- **Contexto / Módulo afectado:** Todas las APIs de SMR con persistencia · `*-api`, `*-application`, `*-domain` (puerto) e `*-infrastructure` (adaptador MyBatis)
- **Responsables:** Equipo Arquitectura Backend

## 1. Contexto y Problema

ADR-008 exige claves de idempotencia en las escrituras críticas, pero dejó pendiente dónde guardarlas. El legado SmartSIG muestra por qué hacen falta: el canal SIAF Web puede enviar dos veces la misma operación porque no tiene clave de idempotencia, y un bucle de reintentos repitió miles de veces la misma consulta y escritura.

En SMR los casos inmediatos son:

- El envío de la ficha de postulación (`Submission`, M02), donde los dobles clics y reintentos del cliente se concentran en la última hora antes del cierre.
- Los envíos de operaciones al SIAF (M07), donde un duplicado tiene efecto financiero.

Restricciones:

- Cada API de SMR administra su propio esquema y no hay librerías comunes entre APIs.
- La clave debe registrarse de forma atómica con el cambio de negocio: si el cambio se revierte, la clave también.
- Redis es una caché con degradación elegante (ADR-004): si falla, el sistema sigue contra la base. Una caché que puede faltar no puede ser la fuente de verdad de la idempotencia.
- El esquema lo administra el DBA (ADR-003): el backend entrega la especificación de la tabla con `/solicitud-dba`.

## 2. Opciones Evaluadas

1. **Tabla `idempotency_keys` en el esquema propio de cada API (Elegida).**
   - Ventajas: la clave y el cambio de negocio se confirman o revierten en la misma transacción local de PostgreSQL; sobrevive a reinicios; cada API es dueña de sus claves, lo que respeta la regla de base de datos por servicio; se puede auditar.
   - Desventajas: cada API necesita su tabla y una limpieza periódica de claves vencidas; agrega una escritura por operación crítica.
2. **Redis con TTL.**
   - Ventajas: expiración automática y baja latencia.
   - Desventajas: no participa en la transacción de PostgreSQL, así que un fallo entre la escritura de negocio y la de Redis deja una clave sin cambio o un cambio sin clave; una caída o una expulsión por memoria pierde claves y abre la puerta a duplicados; contradice el rol de Redis como caché prescindible (ADR-004).
3. **Una tabla central compartida por todas las APIs.**
   - Descartada: vuelve a crear la base compartida que SMR elimina y acopla a todas las APIs a un mismo esquema.

## 3. Decisión Tomada

Cada API de SMR que tenga endpoints de mutación crítica guarda las claves de idempotencia en una tabla `idempotency_keys` de **su propio esquema**.

**Alcance.** Aplica a los endpoints HTTP `POST`/`PATCH` críticos que reciben la cabecera `Idempotency-Key`. Los consumidores de RabbitMQ siguen usando `inbox_events` con el `eventId` del mensaje (ADR-008); son mecanismos distintos y no se mezclan en la misma tabla.

**Contenido de cada registro** (especificación para el DBA, nombres en inglés según ADR-006):

- La clave recibida y la operación a la que pertenece, únicas en conjunto.
- El identificador del usuario o cliente que la envió, para que una clave de un usuario no afecte a otro.
- Un hash del cuerpo de la petición, para detectar la misma clave con otro contenido.
- El estado del procesamiento (en curso o completado) y la respuesta resultante (código HTTP e identificador del recurso creado).
- Fecha de creación y fecha de vencimiento.

**Comportamiento:**

- Primera vez: se registra la clave y se ejecuta el cambio de negocio en **la misma transacción local** MyBatis.
- Repetición con el mismo contenido y operación completada: se devuelve la respuesta guardada sin volver a ejecutar el cambio.
- Repetición mientras la primera sigue en curso: `409 Conflict` (`ConcurrencyConflictException`).
- Misma clave con otro contenido: `422 Unprocessable Entity` (`BusinessRuleViolationException`).
- Todas las respuestas de error salen como `ProblemDetail` (ADR-005).

**Ubicación en la arquitectura hexagonal:**

- `*-api`: el contrato OpenAPI declara la cabecera `Idempotency-Key` como obligatoria en los endpoints críticos; el adaptador REST la valida y la entrega en el comando.
- `*-domain`: puerto de salida para registrar y consultar claves, y las excepciones semánticas.
- `*-application`: el caso de uso consulta el puerto antes de ejecutar efectos y decide según el estado de la clave, sin Spring.
- `*-infrastructure`: adaptador MyBatis (solo DML, `#{...}`, `<resultMap>`) que comparte la transacción con el cambio de negocio, más la limpieza periódica de claves vencidas.

## 4. Consecuencias y Reglas Derivadas

- **Positivas:** se eliminan los envíos dobles de fichas y de operaciones SIAF aunque el cliente reintente; la garantía no depende de la disponibilidad de Redis; cada API conserva la propiedad de sus datos.
- **Riesgos / Compensaciones:**
  - Cada API que la necesite debe pedir su tabla al DBA con `/solicitud-dba` antes de implementar el adaptador.
  - La tabla crece: hace falta una limpieza periódica de claves vencidas, con la ventana de retención definida por cada API según su caso (al menos el tiempo máximo en que un cliente puede reintentar). La limpieza es una tarea de nivel 1 de ADR-012: corre en todas las instancias y borra en lotes con `SKIP LOCKED`.
  - La comparación por hash exige que el cuerpo de la petición se normalice igual en cada intento.
- **Verificación:**
  - Pruebas del caso de uso: una prueba por regla (primera ejecución, repetición completada, repetición en curso, contenido distinto).
  - Pruebas de contrato: la cabecera `Idempotency-Key` es obligatoria en los endpoints críticos del OpenAPI.
  - Prueba de integración: dos peticiones concurrentes con la misma clave producen un solo cambio de negocio.
  - Regla en `.claude/rules/patrones-distribuidos-datos.md` (§3) apuntando a este ADR.
