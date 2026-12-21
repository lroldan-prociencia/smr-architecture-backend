# ADR-013: Contratos de eventos con AsyncAPI y versionado compatible

- **Estado:** Aceptado
- **Ajustado por ADR-026 (16/12/2026):** excepción acotada. El mensaje `audit-entry.v1` no es un evento de integración: lo define M0 (`audit-monitoring-api/src/main/resources/asyncapi/audit-monitoring-audit-entries.yaml`) y lleva datos personales solo con la protección de su tabla de origen (desde el 21/12/2026, sin cifrar el mensaje: los campos `*_enc` y los sensibles van enmascarados; ADR-026 §3.4).
- **Fecha:** 2026-12-09
- **Contexto / Módulo afectado:** Todas las APIs de SMR que publican o consumen eventos de integración · `*-api` (contrato AsyncAPI), `*-infrastructure` (`messaging/`), `*-contract-tests`
- **Responsables:** Equipo Arquitectura Backend

## 1. Contexto y Problema

ADR-010 fija el broker, los exchanges y la routing key `<aggregate>.<event>.v<N>`, pero no define:

- dónde se documenta un evento;
- qué forma tiene su cuerpo;
- qué cambio obliga a pasar de `v1` a `v2`;
- cómo sabe un consumidor que el productor no lo va a romper.

En REST esto lo resuelve el contrato OpenAPI (ADR-005); los eventos no tienen equivalente.

En el legado los mensajes de RabbitMQ no tienen contrato escrito. Productor y consumidor comparten clases a través de la librería `core`, que compilan todos los servicios, así que un cambio en una clase obliga a desplegar a todos a la vez.

Restricciones:

- **No hay librerías comunes entre APIs:** el consumidor no puede importar las clases del productor.
- **El contrato debe vivir con la API productora**, que es su dueña.
- **Formato:** nombres técnicos en inglés y JSON en `camelCase` (ADR-006); sin PII en mensajes (ADR-010).
- **Domain isolation:** `*-domain` no puede quedar atado al formato de un mensaje (ADR-001).

## 2. Opciones Evaluadas

1. **AsyncAPI 3.0 en el repositorio de la API productora, con JSON Schema y versionado compatible (Elegida).**
   - Ventajas:
     - es el equivalente de OpenAPI para mensajería y describe exchanges, routing keys y esquemas en un mismo archivo;
     - se revisa en el mismo PR que el código;
     - no exige infraestructura adicional.
   - Desventajas: la generación de código Java desde AsyncAPI es inmadura, así que los DTO se escriben a mano y se validan con pruebas.
2. **Registro de esquemas centralizado (por ejemplo Apicurio o Confluent Schema Registry).**
   - Ventajas: valida compatibilidad en tiempo de publicación.
   - Desventajas: suma un servicio que operar y está pensado sobre todo para Kafka con Avro o Protobuf.
   - Descartada para el volumen y el equipo de SMR.
3. **Clases de eventos compartidas en una librería.**
   - Descartada: es exactamente el acoplamiento del legado (`core`) y contradice la regla de no tener librerías comunes.
4. **Sin contrato formal, solo documentación libre.**
   - Descartada: no permite pruebas automáticas ni detectar cambios incompatibles.

## 3. Decisión Tomada

### 3.1 Dónde vive el contrato

- Cada API productora mantiene **un archivo AsyncAPI 3.0** con todos sus eventos de integración: `*-api/src/main/resources/asyncapi/<api>-events.yaml`. Queda junto al OpenAPI, como la otra frontera pública de la API.
- **El archivo describe:**
  - el canal (exchange `smr.<api>.events` y routing key);
  - las propiedades AMQP de ADR-010;
  - el esquema JSON de cada versión de cada evento;
  - al menos un ejemplo por mensaje.
- **Idioma:** las descripciones (`summary`, `description`) van en español; los nombres, en inglés.
- **`info.version` del archivo:** sigue SemVer. Sube la versión menor con cambios compatibles y la mayor al publicar una nueva versión incompatible de algún evento.
- **Tareas internas (`smr.<api>.tasks`):** no forman parte del contrato público, porque solo las consume su propia API. Se documentan en el mismo archivo, marcadas como internas.
- **Mapa de contextos:** `mapa-contextos.md` registra qué eventos publica cada contexto y quién los consume.

### 3.2 Forma del mensaje

Todo evento usa el mismo **sobre**, y los datos propios del evento van en `data`:

| Campo | Tipo | Contenido |
| :---- | :--- | :-------- |
| `eventId` | UUID | Igual al `message_id` AMQP y al `event_id` del outbox |
| `eventType` | texto | `<aggregate>.<event>`, sin la versión. Ejemplo: `submission.submitted` |
| `eventVersion` | entero | La `N` de la routing key |
| `occurredAt` | fecha-hora ISO-8601 con zona (UTC) | Momento del hecho de negocio |
| `producer` | texto | Nombre técnico de la API productora |
| `correlationId` | texto | `X-Correlation-Id` de la operación de origen |
| `aggregateType` / `aggregateId` | texto | Agregado al que pertenece el hecho; identificador opaco |
| `aggregateVersion` | entero | `version` del agregado tras el cambio, para que el consumidor detecte desorden |
| `data` | objeto | Datos propios del evento |

Reglas de contenido de `data`:

- **Qué lleva:** el hecho y el estado mínimo que los consumidores conocidos necesitan para reaccionar (identificadores opacos, estado, fechas). No lleva copias completas de la entidad.
  - Si un consumidor necesita más datos, los pide a la API REST del productor con su token `client_credentials`.
- **Datos personales:** sin PII, sin secretos, sin archivos. Los documentos se referencian por identificador.
- **Tamaño:** el mensaje debe ser pequeño; como referencia, menos de 64 KB.
- **Formatos:**
  - fechas en ISO-8601 con zona;
  - montos como texto decimal más código de moneda, nunca como `double`;
  - enumeraciones como texto.
- **Nombres:** el evento se nombra en pasado, en inglés y según `glosario.md`, porque describe un hecho que ya ocurrió (`submission.submitted`, `contest.closed`).

### 3.3 Evento de dominio vs. evento de integración

- **El evento de dominio** (`record` en `*-domain/event/`) es interno y puede cambiar libremente.
- **El evento de integración** es el DTO público que respeta el contrato. Vive en `*-infrastructure/messaging/`, y el adaptador del outbox lo arma a partir del evento de dominio.
- Así, un cambio en el dominio no rompe el contrato sin que alguien lo decida en el mapeo.

### 3.4 Versionado

**Cambios compatibles (mantienen `vN`):**
- agregar un campo opcional a `data`;
- agregar un valor nuevo a una enumeración;
- agregar un tipo de evento nuevo;
- mejorar descripciones.

**Cambios incompatibles (exigen `vN+1`):**
- quitar o renombrar un campo;
- cambiar su tipo o su significado;
- volver obligatorio un campo opcional;
- cambiar la unidad o el formato de un valor.

**Al publicar una versión incompatible:**
- el productor escribe en el outbox **ambas versiones** (`vN` y `vN+1`) en la misma transacción durante un periodo de transición;
- `vN` se marca `deprecated` en el AsyncAPI, con fecha de retiro;
- `vN` se retira solo cuando ningún consumidor registrado en `mapa-contextos.md` lo usa.

**Lector tolerante:** el consumidor
- ignora los campos que no conoce;
- trata los valores de enumeración desconocidos como un caso controlado, sin fallar;
- se enlaza a una versión concreta de la routing key.

Un mensaje que no cumple el esquema es un fallo permanente y va a la DLQ (ADR-010).

### 3.5 Lado consumidor

- El consumidor escribe su **propio DTO** (`record`) en `*-infrastructure/messaging/`, solo con los campos que usa. No importa clases del productor.
- El listener es la capa anti-corrupción: traduce el DTO a un comando propio de `*-application`.
- El consumidor guarda en `*-contract-tests/src/test/resources/asyncapi/<producer>/` una copia fijada del AsyncAPI del productor que usa, y la actualiza de forma deliberada.

## 4. Consecuencias y Reglas Derivadas

- **Positivas:**
  - productor y consumidor se despliegan por separado;
  - los cambios incompatibles se detectan antes de publicar;
  - el sobre común simplifica el inbox, la trazabilidad y la detección de desorden en todas las APIs.
- **Riesgos / Compensaciones:**
  - mantener el AsyncAPI al día es disciplina del equipo productor: un cambio de evento sin cambio de contrato debe frenarse en la revisión del PR;
  - publicar dos versiones en paralelo duplica registros del outbox durante la transición;
  - la copia del contrato en cada consumidor puede quedar desactualizada; las pruebas de contrato del consumidor lo detectan solo al actualizar la copia.
- **Verificación:**
  - **Pruebas de contrato del productor** (`*-contract-tests`):
    - cada evento de integración serializado cumple su JSON Schema del AsyncAPI;
    - cada ejemplo del AsyncAPI es válido.
  - **Pruebas de contrato del consumidor:** los ejemplos de la copia fijada del AsyncAPI se deserializan en su DTO y se traducen al comando esperado, con una prueba por regla.
  - **Prueba del lector tolerante:** un mensaje con un campo desconocido se procesa sin error.
  - **ArchUnit:**
    - los DTO de integración y las clases de AMQP solo viven en `*-infrastructure`;
    - `*-domain` no depende de ellos.
  - **Reglas:** `.claude/rules/patrones-distribuidos-datos.md` (§2) y `.claude/rules/api-openapi.md` apuntan a este ADR.
  - **Pendiente:** extender `/analisis-impacto-contrato` para que también revise los cambios en `asyncapi/*.yaml`.
