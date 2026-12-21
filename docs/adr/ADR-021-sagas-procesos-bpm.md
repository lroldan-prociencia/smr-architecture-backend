# ADR-021: Sagas con estado en el módulo dueño y BPM solo para tareas humanas

- **Estado:** Aceptado
- **Ajustado por ADR-028 (16/12/2026):** el PDF del listado de pago a evaluadores y su firma van a M11 `document-management`, no a `document` de M01.
- **Fecha:** 2026-12-16
- **Contexto / Módulo afectado:** `process-orchestration` (M08) y todos los módulos con procesos de aprobación o integración con SIAF: `contest-submission-evaluation` (M02), `project-monitoring` (M03), `expenditure-execution` (M06) y `siaf-integration` (M07)
- **Responsables:** Equipo Arquitectura Backend

## 1. Contexto y Problema

`adr-resumen.md` tenía pendiente el estilo de las sagas: coreografía o estado explícito. Además, M08 ejecuta el motor BPM (CIB seven), y había que fijar qué hace el motor y qué hacen los módulos.

Se tomó como caso de referencia el pago a evaluadores de SmartSIG, que usa tres procesos Camunda encadenados (`resources/process-bpm/`):

1. `certificado-pagoeval`: aprobación del certificado presupuestal (CCP), envío a SIAF Web y espera de `CCP_APROBADO` o `CCP_RECHAZADO`; si se observa, el solicitante corrige o anula.
2. `solicitud-pagoeval`: aprobación del memo de pago, aviso a la UAF, verificación de documentos (grupo `SOL-PAGOEVAL-DOC-VERIFICAR`) y generación del compromiso anual (grupo `SOL-PAGOEVAL-DOC-CA`); una observación devuelve el memo al solicitante.
3. `solicitud-pagoeval-ca`: envío del compromiso anual (CA) a SIAF y espera de la respuesta; si se aprueba, una persona genera el compromiso mensual (CM) y se envía; si se rechaza, se reenvía el CA.

El código muestra estos problemas:

| # | Problema | Evidencia en SmartSIG |
| :-- | :-- | :-- |
| 1 | El motor escribe en las tablas de negocio con su propio mapper (estados del memo, anulación del certificado, generación del CM, `commit()` manual). La regla de negocio queda repartida entre el motor y la API | `camunda-server` `ConvocatoriaService.aprobarMemoPagoEval`, `anularConvPagoEval`, `generarCMFromSolPagoEval` |
| 2 | El proceso se inicia por Feign después del `commit`. Si la llamada falla, el memo queda enviado sin proceso | `convocatoria.api` `PagoService`: `mapper.commit()` y luego `createProcess` |
| 3 | La respuesta de SIAF se pasa al motor por Feign. Si falla, solo se registra en el log y el proceso espera para siempre | `siaf.api` `InterfazWeb`: `logger.error("Error al disparar evento…")` |
| 4 | El token de SIAF Web viaja como variable del proceso, contra ADR-019 | `generarCMFromSolPagoEval`: `execution.getVariable("token")` |
| 5 | La decisión la envía el frontend como texto (`resultado = 'SI'`, `'NO'`, `'OBSERVAR'`) y el BPMN decide con ese valor, sin que el negocio lo valide | condiciones `${resultado == 'SI'}` |

El volumen actual es bajo (8 memos de `solicitud-pagoeval`, 7 con el proceso abierto), y los procesos BPM no se migran (ADR-020): los en curso terminan en SmartSIG. El diseño puede corregirse sin arrastrar datos.

Restricciones: un esquema por API y sin lectura de esquemas ajenos (`patrones-distribuidos-datos.md`); outbox e inbox (ADR-008, ADR-011); RabbitMQ (ADR-010); eventos versionados (ADR-013); token de SIAF solo en M07 (ADR-019); roles como grupos de Cognito (ADR-015).

## 2. Opciones Evaluadas

1. **Opción A (elegida): BPM para las tareas humanas y saga con estado explícito en el módulo dueño.** M08 modela aprobaciones, observaciones, verificaciones y autorizaciones, y llama a los contratos de los módulos. Cada módulo decide y guarda su estado. La secuencia automática con SIAF (CCP, CA, CM) es una máquina de estados de M06 que habla con M07 por tareas y eventos. Ventajas: la regla de negocio vive en un solo lugar, la secuencia se lee en un solo agregado y nada se pierde entre sistemas. Desventaja: dos niveles de estado (la instancia del proceso y el agregado), que deben mantenerse en sincronía por eventos.
2. **Opción B: todo en el BPM**, como en SmartSIG. Ventaja: el flujo completo se ve en el diagrama. Desventaja: el motor necesita escribir en los datos de varios módulos o llamarlos para cada paso técnico, y termina siendo dueño de la regla de negocio (problema 1). Descartada.
3. **Opción C: solo coreografía por eventos.** Ventaja: no hay orquestador. Desventaja: el orden estricto CCP → aprobación → CA → CM queda repartido en reacciones de cuatro módulos, y no hay un lugar donde ver en qué paso está un pago ni dónde poner tareas humanas. Descartada.

## 3. Decisión Tomada

### 3.1 Reparto de responsabilidades

| Responsable | Hace | No hace |
| :-- | :-- | :-- |
| M08 `process-orchestration` | Instancias de proceso, tareas humanas (asignación por grupo, plazos, historial), decisiones de flujo según la respuesta del módulo, espera de eventos de negocio y temporizadores | Escribir o leer tablas de otros esquemas; guardar datos de negocio, personales o tokens como variables del proceso (solo ids opacos y el resultado tipado de cada paso) |
| Módulo dueño (M02, M03, M06) | Decisión de negocio, validaciones, estado del agregado, documentos y eventos por outbox | Conocer el BPMN o depender del motor |
| M06 `expenditure-execution` | Saga del gasto con estado explícito: CCP, CA, CM, devengado y giro | Tareas humanas (las pide M08) |
| M07 `siaf-integration` | Envío a SIAF con el token del registrador y publicación del resultado (ADR-019) | Decidir qué se envía o qué sigue |

### 3.2 Reglas

1. **El proceso nace de un evento.** El módulo guarda el cambio y su evento en la misma transacción (outbox). M08 lo consume con inbox e inicia la instancia con `businessKey` = id del agregado; si ya existe una instancia activa con esa clave, no crea otra. Nunca se inicia por una llamada después del `commit`.
2. **M08 llama a los contratos REST de los módulos.** Cada paso automático del BPMN es una *external task* de CIB seven atendida por workers que viven en M08 (`*-infrastructure` de M08, uno por módulo destino, con su bulkhead). Los demás módulos no dependen del motor. Cada llamada lleva `Idempotency-Key` = id de la instancia + id de la actividad (ADR-009), token `client_credentials` (ADR-015), `X-Correlation-Id` y timeout, circuit breaker y reintentos acotados. Si el módulo responde `422`, la *external task* termina con un error de negocio BPMN que lleva el flujo a la tarea humana que corresponda. Si la falla es técnica, se reintenta y al agotarse se crea un incidente.
3. **Las tareas humanas se completan en M08, y M08 llama al módulo.** El frontend completa la tarea en M08 con una decisión tipada (por ejemplo `APPROVE`, `OBSERVE` con comentario, o `CANCEL`), nunca con un texto libre. M08 verifica que el usuario sea el asignado o pertenezca al grupo candidato, y llama al comando del módulo con el id de la persona que actúa. El módulo valida su regla y su permiso (`@PreAuthorize` con el scope del cliente M08 y el actor). Si el módulo rechaza, la tarea no se completa y el usuario ve el `ProblemDetail`.
4. **Las sagas con SIAF son del módulo dueño, no del BPM.** CCP, CA y CM son agregados de M06 con estados explícitos (`PENDING` → `SENT` → `APPROVED` o `REJECTED`, más `REAUTHORIZATION_REQUIRED` de ADR-019). M06 envía la tarea a M07 por outbox (`smr.siaf-integration.tasks`) y recibe el resultado por inbox. Al cambiar de estado publica su evento (por ejemplo `annual-commitment.approved.v1`). M08 solo espera ese evento y lo correlaciona con la instancia por `businessKey`. Un evento repetido lo descarta el inbox, y uno que no se pudo entregar lo reintenta RabbitMQ: no se pierde.
5. **Coreografía solo para avisar.** Entre módulos, sin proceso humano de por medio, se usan eventos (por ejemplo, M09 construye sus lecturas o M01 notifica). Cuando hay un orden obligatorio de pasos, el dueño de la secuencia guarda su estado (regla 4) o la coordina M08 (regla 2).
6. **Sin compensación automática en SIAF.** Lo aprobado en SIAF no se deshace solo. Un rechazo vuelve a una tarea humana (corregir y reenviar, o anular), como hoy. Anular un CCP o un CA aprobado es una operación nueva (`CANCELLATION`) que decide una persona. Las compensaciones automáticas solo se usan dentro de SMR y sobre datos propios (por ejemplo, liberar una reserva de saldo programado en M05).
7. **Procesos atascados.** Toda espera de un evento externo lleva un temporizador de límite. Al vencer, crea una tarea de revisión para el grupo responsable, sin cancelar nada. El plazo va en `@ConfigurationProperties` de M08 por tipo de espera y está por confirmar con PROCIENCIA.
8. **Autorización de SIAF como tarea humana.** Cuando un paso necesita el token del registrador (enviar CA o CM), la tarea humana la completa el registrador: autoriza en M07 (ADR-019) y luego completa la tarea en M08. El token nunca pasa por M08 ni queda como variable del proceso.
9. **Grupos y BPMN.** Los grupos candidatos son grupos `smr-<role>` de Cognito (ADR-015), no los de SmartSIG (`SOL-PAGOEVAL-*`). Los BPMN se versionan en el repositorio de M08 y no llevan expresiones que llamen a servicios Java de otros módulos.

### 3.3 Caso de referencia: pago a evaluadores

1. **M02:** el especialista arma el listado de pago (`EvaluatorPaymentList`) con las evaluaciones `SUBMITTED` (incluidas las excluidas por control de calidad) y las tarifas de la convocatoria, y congela la cuenta bancaria de cada evaluador (`BankAccountDetails` de M01). El PDF va a `document` de M01 y se firma con FIRMA PERÚ (ADR-018). Al enviarlo publica `evaluator-payment-list.submitted.v1`.
2. **M08** inicia el proceso de pago con ese evento. Tareas humanas: aprobación del jefe y verificación de documentos de la UAF. Cada decisión llama a M02, que cambia el estado del listado. Una observación crea la tarea de corrección para el solicitante, que corrige y reenvía o anula.
3. **Listado aprobado:** M08 llama a M06 para pedir el compromiso del pago. M06 valida el saldo con M05, crea el CCP (si la convocatoria aún no lo tiene) y el CA, y lleva su saga con M07.
4. **M08** espera `annual-commitment.approved.v1` o `annual-commitment.rejected.v1`. Si se aprueba, crea la tarea del registrador para autorizar el CM; si se rechaza, crea la tarea de corrección.
5. **El cierre** llega con los eventos de M06 (CM aprobado y, después, devengado y giro). M02 los consume y marca cada pago del listado.

Los demás procesos (CCP de convocatorias, solicitudes de desembolso de M03) siguen el mismo patrón y se diseñan al construir cada módulo.

## 4. Consecuencias y Reglas Derivadas

- **Positivas:**
  - la regla de negocio y los datos quedan solo en el módulo dueño;
  - el motor no tiene acceso a la base de los módulos;
  - el inicio y el avance de cada proceso no se pierden, por outbox, inbox y reintentos de RabbitMQ;
  - el token de SIAF se queda en M07;
  - el estado de un pago se lee en un agregado de M06 y el de su aprobación en una instancia de M08.
- **Riesgos y compensaciones:**
  - **Dos estados que conciliar:** la instancia del proceso y el agregado. Los temporizadores de la regla 7 y un tablero de M08 de instancias esperando eventos detectan desfases.
  - **Llamadas repetidas:** las llamadas de M08 a los módulos deben ser idempotentes (ADR-009), porque el motor puede repetir una *external task*.
  - **Cambios de modelo:** un cambio de BPMN no debe romper las instancias en curso. Se migran con las herramientas de CIB seven o se dejan terminar en la versión anterior.
  - **Eventos de correlación:** los eventos que espera M08 son contrato (ADR-013) y se versionan como cualquier evento.
- **Verificación:**
  - ArchUnit en M08: ningún mapper ni `DataSource` apunta a esquemas de otros módulos; los workers solo usan clientes REST de `*-infrastructure/client/`.
  - Revisión de los BPMN: sin expresiones con beans de otros módulos y sin variables con tokens o datos personales.
  - Pruebas de contrato de los comandos que llama M08, con su `Idempotency-Key`.
  - Prueba de integración del caso de referencia: un evento repetido no crea dos instancias, y un rechazo de SIAF lleva a la tarea de corrección.
