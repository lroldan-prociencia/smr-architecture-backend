# ADR-017: M01 como una sola API `platform-security` con módulos internos aislados

- **Estado:** Aceptado
- **Ajustado por ADR-028 (16/12/2026):** el módulo interno `document` (§3.1, §3.3 y §3.4) sale a la API M11 `document-management`. `platform-security` queda con `access`, `person`, `catalog` y `notification`, sin rutas sin JWT, y entrega a M11 el DNI del firmante por una operación interna.
- **Ajustado por ADR-029 (aceptado el 21/12/2026):** `access` autentica a los usuarios (contraseña y segundo factor por correo), emite su token y guarda roles y menús por rol; ya no sincroniza grupos con Cognito (§1, §3.1). M01 vuelve a tener rutas sin JWT: inicio de sesión, código, renovación y recuperación de contraseña (ADR-029 §3.3).
- **Fecha:** 2026-12-09
- **Contexto / Módulo afectado:** M01 Plataforma y Seguridad · nueva API `platform-security` (esquema sugerido `ssg_security`) y sus consumidores
- **Responsables:** Equipo Arquitectura Backend

## 1. Contexto y Problema

En SmartSIG lo que la propuesta agrupa como M01 está repartido en varios desplegables:

| Desplegable del legado | Qué hace hoy |
| :--------------------- | :----------- |
| `oauth-server` | Emite los tokens y valida el inicio de sesión (con las fallas descritas en ADR-015) |
| `core.api` | Módulos `user` (usuarios, roles, permisos, menús, sesiones), `persona` y `personal` (maestro de personas), `notification` (correo, push y aviso en pantalla), `mant` (catálogos) y `app` (aplicaciones) |
| `storage.api` | Archivos y sus versiones |

Además están `config-server`, `eureka-server` y `gateway-server`, que son infraestructura y no forman parte de ningún grupo de negocio.

La propuesta de grupos (*SmartSIG - Propuesta de grupos Backend*) define que todo M01 pasa a ser **una sola API, `platform-security`**, con el esquema sugerido `ssg_security`. Sus datos propios son usuarios, roles, permisos, catálogos, documentos y notificaciones.

El informe de SmartSIG señala tres hechos relevantes para esta API:
- Notificaciones y documentos son buenos candidatos a separarse, porque aíslan fallos y la exposición pública de archivos.
- El maestro de personas debe tener un solo escritor (M01).
- Hoy cinco módulos escriben las tablas de archivos y cuatro escriben datos personales.

Restricciones:

- La emisión de tokens pasa a Amazon Cognito (ADR-015). No forma parte de ninguna API.
- Cada API es dueña de su esquema; otras APIs no leen sus tablas.
- No hay librerías comunes.

## 2. Opciones Evaluadas

1. **Una sola API `platform-security` con módulos internos aislados (Elegida).**
   - Ventajas:
     - sigue la propuesta acordada;
     - es un solo despliegue, un solo esquema y un solo contrato que mantener;
     - las transacciones entre usuarios, personas y permisos son locales.
   - Desventajas: un fallo grave, como agotar el pool o la memoria, en documentos o notificaciones puede afectar la consulta de permisos si no se aísla dentro del proceso.
2. **Varias APIs (por ejemplo `identity-access`, `documents`, `notifications`).**
   - Ventajas: aislamiento total de fallos y de exposición, y escalado independiente.
   - Desventajas: más despliegues, esquemas y contratos antes de que el volumen lo exija; se aparta de la propuesta.
   - No se adopta ahora. Queda como evolución con los criterios de §3.5.
3. **Mantener la división del legado (`core`, `storage` y un servidor de tokens).**
   - Descartada: el servidor de tokens desaparece (ADR-015) y `core` concentra responsabilidades sin frontera clara.

## 3. Decisión Tomada

### 3.1 Alcance de `platform-security`

| Módulo interno | Responsabilidad | Origen en el legado |
| :------------- | :-------------- | :------------------ |
| `access` | Usuarios de SMR, roles, permisos, menús y aplicaciones; sincroniza los grupos con Cognito (ADR-015 §3.4) | `core.api` `user` y `app` |
| `person` | Maestro de personas y su personal: **único escritor** de los datos personales; las demás APIs los obtienen por su API o por eventos, con datos enmascarados según el permiso | `core.api` `persona` y `personal` |
| `catalog` | Catálogos (`CatalogItem`, `CatalogType`) | `core.api` `mant` |
| `document` | Archivos, versiones y firma (Firma Perú) | `storage.api` |
| `notification` | Correo, push y aviso en pantalla; consume eventos de las demás APIs en lugar de que cada una envíe sus propios correos (ADR-012) | `core.api` `notification` |

**Fuera del alcance:**
- **Emisión de tokens:** Cognito (ADR-015).
- **`config-server`:** se reemplaza por `backend-config` (ADR-007).
- **`eureka-server` y `gateway-server`:** son infraestructura y no se trasladan a esta API.

### 3.2 Nombre técnico

`platform-security` es el `<api>` en todas las convenciones:

| Elemento | Valor |
| :------- | :---- |
| Exchange de eventos | `smr.platform-security.events` (ADR-010) |
| Colas | `smr.platform-security.<purpose>`, por ejemplo `smr.platform-security.notification-dispatch` |
| *Resource server* y scopes | `smr-platform-security/<resource>:<action>` (ADR-015) |
| Problemas de negocio | `urn:smr:problem:platform-security:<code>` (ADR-016) |
| Esquema (propuesta al DBA) | `ssg_security` |

### 3.3 Aislamiento entre módulos dentro de la API

- **Paquetes por módulo:** dentro de cada capa hexagonal, con la forma `…domain.<module>`, `…application.<module>` e `…infrastructure.<module>`.
- **Sin acceso directo entre módulos:** un módulo no usa los puertos, mappers ni tablas de otro. Si lo necesita, llama al caso de uso público del otro módulo en `*-application`. Lo verifica ArchUnit.
- **Bulkheads y pools separados:** `document` (entrada/salida de archivos) y `notification` (envíos externos) tienen sus propios bulkheads y pools de hilos. No pueden agotar las conexiones que usan `access` y `person`.
- **Colas propias:** cada módulo asíncrono tiene sus colas, y una DLQ llena de `notification` no detiene a los demás.
- **Eventos propios:** cada módulo publica sus eventos de integración en el exchange de la API con su propio agregado en la routing key, por ejemplo `person.updated.v1` o `document.signed.v1`.

### 3.4 Cómo la usan las demás APIs

- **Datos de personas y catálogos:** por REST con `client_credentials` y caché con TTL en el consumidor, o mediante eventos para mantener una proyección propia. Nunca leyendo `ssg_security`.
- **Autorización:** las APIs **no consultan `platform-security` en cada petición**. Autorizan con el token (scopes y grupos) y sus propios datos (ADR-015 §3.3).
- **Documentos:** otra API sube y consulta archivos por el contrato de `document`. Por ejemplo, el PDF de la ficha de M02 o el de vinculación de M03.
- **Notificaciones:** se envían publicando un evento de negocio, que `notification` consume. Ninguna API llama a un servicio de correo por su cuenta.

### 3.5 Criterios para separar un módulo en su propia API

Un módulo se extrae a una API propia, con un ADR nuevo, si cumple al menos uno:

- necesita escalar distinto al resto, por ejemplo picos de archivos en los cierres de convocatoria;
- tiene una exposición de seguridad distinta, por ejemplo descargas o subidas públicas;
- sus fallos afectan a `access` a pesar de los bulkheads;
- su equipo o su ciclo de despliegue se separa.

El aislamiento de §3.3 mantiene esa extracción como un cambio de despliegue, sin rediseñar el dominio.

## 4. Consecuencias y Reglas Derivadas

- **Positivas:**
  - un solo lugar escribe los datos personales y los permisos;
  - se reemplazan tres desplegables por una API;
  - las notificaciones dejan de estar repartidas en JOBs y servicios;
  - los módulos quedan listos para separarse si hace falta.
- **Riesgos / Compensaciones:**
  - un error de memoria o un despliegue fallido afecta a todos los módulos a la vez; los bulkheads acotan el agotamiento de recursos, pero no esos casos;
  - `document` hereda un volumen alto (en el legado, 1,51 millones de versiones y 3,19 TiB) y fallas de seguridad de archivos. El almacenamiento de binarios y sus controles se definen al diseñar Documentos (Ola 2);
  - el esquema `ssg_security` y sus tablas se piden al DBA con `/solicitud-dba`.
- **Verificación:**
  - **ArchUnit:**
    - ningún módulo usa los puertos, mappers o paquetes de infraestructura de otro módulo;
    - la comunicación entre módulos pasa por los casos de uso de `*-application`.
  - **Pruebas de integración:** una caída simulada del proveedor de correo no afecta la consulta de permisos (bulkhead).
  - **Registro:** `.claude/rules/mapa-contextos.md` registra `platform-security` como contexto.
