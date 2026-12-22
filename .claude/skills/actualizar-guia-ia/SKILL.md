---
name: actualizar-guia-ia
description: Regenera docs/ia-backend.docx (documentación de .claude/CLAUDE.md, service-template/README.md y toda la carpeta .claude/) con docs/ai/generar-ia-backend.py, revisando antes que los textos explicativos del generador sigan vigentes. Úsalo solo cuando el usuario lo pida de forma explícita; no lo ejecutes ni lo sugieras por cada cambio de CLAUDE.md, reglas, subagentes, skills, hooks o settings.json.
---

# Actualización de la Guía de IA (`docs/ia-backend.docx`)

El documento se **genera** desde los archivos fuente; nunca lo edites a mano (los cambios se perderían en la siguiente regeneración). Contenido que se copia automáticamente: `.claude/CLAUDE.md`, `service-template/README.md`, cada archivo de `.claude/rules/`, `.claude/agents/`, `.claude/skills/` y `.claude/settings.json`. Contenido redactado dentro del script (constantes en `docs/ai/generar-ia-backend.py`): introducciones de sección, categorías de permisos, descripción de hooks y observaciones.

## Paso 1: Detectar qué cambió

1. `docs/ia-backend.docx` no se versiona (`.gitignore`): detecta qué cambió comparando las fechas de modificación de `.claude/` (incluido `.claude/CLAUDE.md`), `service-template/README.md` y `docs/ai/` con la del `.docx`; `git status --porcelain` y `git diff --stat` sobre esas rutas ayudan a ver el detalle.
2. Si cambió `.claude/settings.json`: verifica que cada regla nueva de `allow`/`ask`/`deny` encaje en alguna categoría de `PERMISSION_CATEGORIES`; si no, el documento la mostrará en "Otras (sin categoría)". Propón al usuario la categoría y el motivo.
3. Si cambió un script de `.claude/hooks/` o se registró uno nuevo: contrasta su comportamiento real con `HOOK_DESCRIPTIONS` y `HOOK_OBSERVATIONS` y propón el texto actualizado.
4. Si hay reglas, subagentes o skills nuevos: se incluyen solos (al final de su sección). Si deben ir en otra posición, propón añadirlos a `RULES_ORDER`, `AGENTS_ORDER` o `SKILLS_ORDER`.

## Paso 2: Actualizar el generador (solo si el Paso 1 lo requiere)

- Edita únicamente las constantes del bloque "Configuración del contenido" de `docs/ai/generar-ia-backend.py`, con texto en español y los identificadores técnicos en inglés entre backticks. Pide confirmación al usuario antes de editar (`docs/**` está en `ask`).

## Paso 3: Regenerar y verificar

1. Desde la raíz del repositorio ejecuta: `python docs/ai/generar-ia-backend.py`.
2. Confirma en la salida el número de entradas de índice y que no haya errores.
3. Verifica que el `.docx` sea un ZIP con XML bien formado:
   `python -c "import zipfile,xml.dom.minidom as m;z=zipfile.ZipFile('docs/ia-backend.docx');[m.parseString(z.read(n)) for n in z.namelist() if n.endswith(('.xml','.rels'))];print('OK')"`

## Paso 4: Entrega

Resume en español: qué secciones cambiaron, si se actualizaron constantes del generador y recuerda al usuario que al abrir el documento en Word acepte **actualizar los campos** para recalcular los números de página del índice.
