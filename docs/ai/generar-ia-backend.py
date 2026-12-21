"""Regenera docs/ia-backend.docx a partir de .claude/CLAUDE.md, el README del template y la carpeta .claude/.

Uso (desde la raíz del repositorio backend/):

    python docs/ai/generar-ia-backend.py                     # sobrescribe docs/ia-backend.docx
    python docs/ai/generar-ia-backend.py -o salida.docx      # escribe en otra ruta
    python docs/ai/generar-ia-backend.py --plantilla x.docx  # usa otra plantilla de estilos

El documento conserva los estilos, numeración y pie de página de la plantilla (por defecto, el propio
docs/ia-backend.docx) y reconstruye todo el contenido. Las reglas, subagentes y skills nuevos se
incluyen automáticamente. Los textos explicativos propios del documento (introducciones de sección,
categorías de permisos y descripción de hooks) están en las constantes de este script: actualízalos
cuando cambie su significado.

Solo usa la biblioteca estándar de Python 3.10+. Al abrir el .docx, Word ofrece actualizar los campos:
acéptalo para recalcular los números de página del índice.
"""
from __future__ import annotations

import argparse
import datetime as dt
import json
import re
import subprocess
import sys
import zipfile
from dataclasses import dataclass, field
from pathlib import Path
from xml.sax.saxutils import escape

# ---------------------------------------------------------------------------------------------
# Configuración del contenido
# ---------------------------------------------------------------------------------------------

SERVICE_DIR = "service-template"

RULES_ORDER = [
    "estandares-codigo.md",
    "glosario.md",
    "mapa-contextos.md",
    "adr-resumen.md",
    "dominio-aplicacion.md",
    "api-openapi.md",
    "infraestructura-persistencia-cache.md",
    "patrones-distribuidos-datos.md",
    "resiliencia-seguridad-operacion.md",
    "bootstrap-archunit.md",
]
AGENTS_ORDER = [
    "arquitecto-dominio.md",
    "especialista-api-contratos.md",
    "especialista-persistencia-cache.md",
    "auditor-archunit.md",
    "documentador-backend.md",
]
SKILLS_ORDER = [
    "nuevo-endpoint",
    "solicitud-dba",
    "revision-pull-request",
    "analisis-impacto-contrato",
    "escribir-pruebas",
    "crear-adr",
    "documentar",
    "actualizar-guia-ia",
]

INTRO_SERVICE = (
    f"`{SERVICE_DIR}` es la plantilla de referencia para crear nuevos microservicios backend: contiene la "
    "estructura multimódulo hexagonal, la configuración base, el manejo de errores `ProblemDetail`, el filtro "
    "de `X-Correlation-Id`, la caché Redis con degradación controlada y las pruebas ArchUnit, sin lógica de "
    "negocio. Para un servicio nuevo se copia la carpeta y se renombran los módulos, el paquete "
    "`com.smr.template` y el contrato OpenAPI con el concepto de negocio del glosario. Cada microservicio "
    "mantiene su documentación de arquitectura en `<servicio>/docs/` (ver `@documentador-backend`). "
    "A continuación se incluye su `README.md`."
)
INTRO_RULES = (
    "Las reglas se cargan automáticamente en el contexto de Claude Code. Las que declaran `paths` solo se "
    "aplican cuando se trabaja con archivos que coinciden con esas rutas (relativas a la raíz del repositorio, "
    "por eso usan el prefijo `**/`); las que no lo declaran se aplican siempre, en todo el repositorio."
)
INTRO_AGENTS = (
    "Cada subagente es un especialista con su propio contexto, herramientas y modelo. Claude Code les delega "
    "tareas según su descripción, o se invocan explícitamente con `@nombre`. Los subagentes no pueden invocar "
    "a otros subagentes: la coordinación entre ellos la hacen las skills."
)
INTRO_SKILLS = (
    "Las skills son procedimientos reutilizables que se invocan con `/nombre` seguido de los argumentos del "
    "requerimiento (disponibles dentro de la skill como `$ARGUMENTS`)."
)
INTRO_SETTINGS = (
    "El archivo `.claude/settings.json` aplica a todo el equipo y se versiona con la carpeta `.claude/`. Define qué "
    "puede hacer Claude Code sin preguntar, qué requiere confirmación explícita del desarrollador y qué tiene "
    "prohibido. Además registra dos hooks que validan automáticamente los comandos y las ediciones."
)
PERMISSION_EVALUATION = [
    "**Orden de precedencia:** `deny` → `ask` → `allow`. Si una acción coincide con una regla `deny`, se bloquea "
    "aunque también coincida con `allow`; si coincide con `ask`, se pide confirmación aunque exista una regla "
    "`allow` más general.",
    "**Acciones no listadas:** Lo que no coincide con ninguna regla sigue el modo de permisos de la sesión (por "
    "defecto, Claude Code pregunta antes de ejecutar).",
    "**Sintaxis:** `Herramienta(patrón)`. `Read`, `Edit` y `Write` usan patrones de rutas relativos a la raíz del "
    "repositorio (`**` = cualquier subcarpeta); `Bash` usa prefijos de comando (`*` = cualquier texto).",
    "**Configuración local:** `.claude/settings.local.json` (personal de cada desarrollador) solo define variables de "
    "entorno personales (`JAVA_HOME`, `MAVEN_HOME`) y no modifica estos permisos.",
]

# (lista, categoría, motivo, función que decide si la regla pertenece a la categoría)
PERMISSION_CATEGORIES = {
    "allow": [
        ("Lectura de código y documentación", "Leer el código fuente, los POM, la guía, la documentación y la configuración de Claude Code.",
         lambda r: r.startswith("Read(")),
        ("Edición de código fuente", "Crear y modificar archivos bajo cualquier `src/` (salvo las excepciones de `ask`).",
         lambda r: r.startswith(("Edit(", "Write("))),
        ("Compilación y pruebas Maven", "Compilar y ejecutar pruebas, incluidos los comandos por módulo de la guía (`-pl <modulo> -am`, `-f`).",
         lambda r: r.startswith("Bash(mvn")),
        ("Diagnóstico", "Verificar la versión del JDK.", lambda r: r.startswith("Bash(java")),
        ("Git de solo lectura", "Consultar el estado, las diferencias y el historial sin modificar el repositorio.",
         lambda r: r.startswith("Bash(git")),
    ],
    "ask": [
        ("Configuración externa y secretos", "Contiene cadenas de conexión y credenciales por entorno; el desarrollador decide si Claude puede verlas o cambiarlas.",
         lambda r: "backend-config" in r),
        ("Documentación", "Es material que leen otros equipos; los cambios se revisan antes de aplicarse.",
         lambda r: "docs/" in r or "README" in r),
        ("Build", "Cambiar dependencias o instalar artefactos afecta a todos los módulos.",
         lambda r: "pom.xml" in r or "install" in r),
        ("Contrato API", "El contrato OpenAPI es la frontera con Frontend y otros consumidores.", lambda r: "openapi" in r),
        ("Configuración de la aplicación", "Controla pools, seguridad, Actuator y Virtual Threads.", lambda r: "application" in r),
        ("SQL de MyBatis", "Toda sentencia SQL se revisa para confirmar que es solo DML, vistas o `CALLABLE`.", lambda r: "mapper" in r),
        ("Publicación de cambios", "El commit y el push los decide el desarrollador.", lambda r: r.startswith("Bash(git")),
        ("Contenedores", "Construir o ejecutar imágenes consume recursos y puede publicar puertos.", lambda r: r.startswith("Bash(docker")),
    ],
    "deny": [
        ("Secretos y producción", "Evita que credenciales o configuración productiva entren al contexto del modelo.",
         lambda r: r.startswith("Read(")),
        ("Migraciones y scripts SQL", "El esquema es responsabilidad exclusiva del DBA; el backend no ejecuta migraciones ni versiona scripts `.sql`; solo entrega solicitudes con `/solicitud-dba`.",
         lambda r: "migration" in r or ".sql" in r or "flyway" in r or "liquibase" in r),
        ("Operaciones destructivas o privilegiadas", "Evita borrados masivos irreversibles y la elevación de privilegios.",
         lambda r: r.startswith(("Bash(rm", "Bash(sudo"))),
        ("Acceso y transferencia remota", "Impide conectarse a servidores o sacar archivos del equipo.",
         lambda r: r.startswith(("Bash(ssh", "Bash(scp", "Bash(sftp", "Bash(rsync"))),
        ("Publicación y despliegue", "Los artefactos se publican solo desde el pipeline de CI/CD.",
         lambda r: "publish" in r or "deploy" in r),
        ("Reescritura del historial remoto", "Un push forzado puede borrar trabajo de otros desarrolladores.",
         lambda r: r.startswith("Bash(git push")),
    ],
}
PERMISSION_TITLES = {
    "allow": "Permitido sin confirmación (allow)",
    "ask": "Requiere confirmación (ask)",
    "deny": "Prohibido (deny)",
}
PERMISSION_THIRD_COLUMN = {"allow": "Qué habilita", "ask": "Motivo", "deny": "Motivo"}

HOOKS_INTRO = (
    "Los hooks son scripts que Claude Code ejecuta antes o después de usar una herramienta. Si un script termina "
    "con código 2, la acción se bloquea (`PreToolUse`) o el error se devuelve a Claude (`PostToolUse`) para que "
    "corrija su enfoque."
)
HOOK_DESCRIPTIONS = {
    "validar-comandos-bash.sh": (
        "Bloquea DDL solo cuando el comando ejecuta SQL (`psql`, `pgcli`, `sqlplus`, `sqlcmd`, `mysql`…), la "
        "ejecución de scripts SQL (`-f`), las herramientas de migración, la creación de archivos `.sql`, el acceso remoto "
        "(`sudo`, `ssh`, `scp`, `sftp`, `rsync`), la publicación (`npm publish`, `mvn deploy`), `git push` "
        "forzado (`--force`, `--force-with-lease`, `-f`, `+refspec`) y `rm -rf` en sus variantes, aunque "
        "aparezcan encadenados con `;`, `&&` o tuberías. No bloquea búsquedas de texto (`grep \"DROP\"`) ni "
        "términos de negocio como `Grant`."
    ),
    "verificar-compilacion.sh": (
        "Si se editó un mapper XML de MyBatis, valida que esté bien formado con `xmllint`. Si se editó un "
        "`.java`, un `pom.xml` o un mapper, localiza el `pom.xml` padre del microservicio subiendo desde el "
        "archivo y ejecuta `mvn -q -o -f <pom> -pl <modulo> -am test-compile` solo sobre el módulo afectado, "
        "devolviendo las líneas `[ERROR]`."
    ),
}
HOOK_OBSERVATIONS = [
    "**Dependencias de los hooks:** Necesitan `bash` (Git Bash en Windows) y `jq` para leer la entrada JSON. "
    "`xmllint` es opcional: si no está instalado, la validación de los mapper XML se omite sin avisar.",
    "**Compilación offline:** `verificar-compilacion.sh` usa `-o`; las dependencias deben estar en el "
    "repositorio Maven local (basta una compilación con red la primera vez).",
    "**Complemento de `deny`:** Las reglas de permisos comparan patrones fijos; el hook revisa el comando "
    "completo con expresiones regulares y cubre variantes que la lista `deny` no puede expresar.",
    "**Creación frente a edición:** Las reglas `ask` sobre contratos OpenAPI, `application*.yml`, mappers XML, "
    "`pom.xml` y README cubren tanto `Edit` como `Write`.",
]

# ---------------------------------------------------------------------------------------------
# Generación de WordprocessingML
# ---------------------------------------------------------------------------------------------

ARIAL = '<w:rFonts w:ascii="Arial" w:hAnsi="Arial" w:cs="Arial"/>'
TABLE_WIDTH = 9306
HEADING_STYLES = {1: "Ttulo1", 2: "Ttulo2", 3: "Ttulo3", 4: "Ttulo4", 5: "Ttulo5", 6: "Ttulo6"}
BULLET_NUM_ID = 1
DECIMAL_ABSTRACT_ID = 1
MONTHS = ["enero", "febrero", "marzo", "abril", "mayo", "junio", "julio", "agosto", "septiembre",
          "octubre", "noviembre", "diciembre"]

INLINE_TOKEN = re.compile(
    r"(?P<code>`[^`]+`)"
    r"|(?P<link>\[(?P<ltext>[^\]]+)\]\((?P<lurl>[^)]+)\))"
    r"|(?P<bold>\*\*)"
    r"|(?P<ital>(?<![\w])_(?=\S)|(?<=\S)_(?![\w]))"
)


def run(text: str, *, bold=False, italic=False, code=False, size: int | None = None, rstyle: str | None = None) -> str:
    if not text:
        return ""
    props = []
    if code:
        props.append('<w:rStyle w:val="InlineCode"/>')
    elif rstyle:
        props.append(f'<w:rStyle w:val="{rstyle}"/>')
    props.append(ARIAL)
    if bold:
        props.append("<w:b/><w:bCs/>")
    if italic:
        props.append("<w:i/><w:iCs/>")
    if size:
        props.append(f'<w:sz w:val="{size}"/><w:szCs w:val="{size}"/>')
    parts = text.split("\t")
    body = '<w:tab/>'.join(f'<w:t xml:space="preserve">{escape(p)}</w:t>' for p in parts)
    return f"<w:r><w:rPr>{''.join(props)}</w:rPr>{body}</w:r>"


def inline(text: str, *, base_bold=False) -> str:
    """Convierte Markdown en línea (**negrita**, _cursiva_, `código`, [enlace](url)) en runs."""
    out = []
    bold, italic = base_bold, False
    pos = 0
    for m in INLINE_TOKEN.finditer(text):
        out.append(run(text[pos:m.start()], bold=bold, italic=italic))
        if m.group("code"):
            out.append(run(m.group("code")[1:-1], bold=bold, italic=italic, code=True))
        elif m.group("link"):
            out.append(run(m.group("ltext").strip("`"), bold=bold, italic=italic, code=m.group("ltext").startswith("`")))
        elif m.group("bold"):
            bold = not bold if not base_bold else bold
        elif m.group("ital"):
            italic = not italic
        pos = m.end()
    out.append(run(text[pos:], bold=bold, italic=italic))
    return "".join(out)


def paragraph(content: str, style: str | None = None, *, num: tuple[int, int] | None = None,
              bookmark: tuple[int, str] | None = None) -> str:
    ppr = []
    if style:
        ppr.append(f'<w:pStyle w:val="{style}"/>')
    if num:
        ppr.append(f'<w:numPr><w:ilvl w:val="{num[1]}"/><w:numId w:val="{num[0]}"/></w:numPr>')
    ppr.append(f"<w:rPr>{ARIAL}</w:rPr>")
    if bookmark:
        bid, name = bookmark
        content = f'<w:bookmarkStart w:id="{bid}" w:name="{name}"/>{content}<w:bookmarkEnd w:id="{bid}"/>'
    return f"<w:p><w:pPr>{''.join(ppr)}</w:pPr>{content}</w:p>"


def table(rows: list[list[str]], widths: list[int] | None = None) -> str:
    ncols = max(len(r) for r in rows)
    rows = [r + [""] * (ncols - len(r)) for r in rows]
    if widths is None:
        weights = [max(6, min(60, max(len(r[c]) for r in rows))) for c in range(ncols)]
        total = sum(weights)
        widths = [int(TABLE_WIDTH * w / total) for w in weights]
    widths[-1] = TABLE_WIDTH - sum(widths[:-1])
    border = '<w:{0} w:val="single" w:sz="4" w:space="0" w:color="D0D7DE"/>'
    borders = "".join(border.format(side) for side in ("top", "left", "bottom", "right", "insideH", "insideV"))
    xml = [
        f'<w:tbl><w:tblPr><w:tblW w:w="{TABLE_WIDTH}" w:type="dxa"/><w:tblBorders>{borders}</w:tblBorders>'
        '<w:tblLayout w:type="fixed"/><w:tblCellMar><w:top w:w="60" w:type="dxa"/><w:left w:w="100" w:type="dxa"/>'
        '<w:bottom w:w="60" w:type="dxa"/><w:right w:w="100" w:type="dxa"/></w:tblCellMar>'
        '<w:tblLook w:val="04A0" w:firstRow="1" w:lastRow="0" w:firstColumn="1" w:lastColumn="0" w:noHBand="0" w:noVBand="1"/>'
        "</w:tblPr><w:tblGrid>" + "".join(f'<w:gridCol w:w="{w}"/>' for w in widths) + "</w:tblGrid>"
    ]
    for i, row in enumerate(rows):
        header = i == 0
        trpr = "<w:cantSplit/><w:tblHeader/>" if header else "<w:cantSplit/>"
        xml.append(f"<w:tr><w:trPr>{trpr}</w:trPr>")
        for c, cell in enumerate(row):
            shd = '<w:shd w:val="clear" w:color="auto" w:fill="F6F8FA"/>' if header else ""
            xml.append(f'<w:tc><w:tcPr><w:tcW w:w="{widths[c]}" w:type="dxa"/>{shd}</w:tcPr>'
                       f"{paragraph(inline(cell, base_bold=header), 'TableText')}</w:tc>")
        xml.append("</w:tr>")
    xml.append("</w:tbl>")
    return "".join(xml) + paragraph("", "TableSpacer")


@dataclass
class Builder:
    body: list[str] = field(default_factory=list)
    toc: list[tuple[int, str, str]] = field(default_factory=list)  # (nivel, texto, bookmark)
    decimal_lists: int = 0
    bookmark_seq: int = 0

    def heading(self, level: int, text: str) -> None:
        level = max(1, min(level, 6))
        bookmark = None
        if level <= 2:
            self.bookmark_seq += 1
            name = f"_Toc{246900000 + self.bookmark_seq}"
            bookmark = (self.bookmark_seq, name)
            self.toc.append((level, text, name))
        self.body.append(paragraph(inline(text), HEADING_STYLES[level], bookmark=bookmark))

    def para(self, text: str, style: str | None = None) -> None:
        self.body.append(paragraph(inline(text), style))

    def bullets(self, items: list[str]) -> None:
        for item in items:
            self.body.append(paragraph(inline(item), "Prrafodelista", num=(BULLET_NUM_ID, 0)))

    def new_decimal_list(self) -> int:
        self.decimal_lists += 1
        return 1 + self.decimal_lists  # numId 1 = viñetas; 2.. = listas numeradas

    def code(self, lines: list[str], size: int = 16) -> None:
        for line in lines or [""]:
            self.body.append(paragraph(run(line.replace("\t", "    "), size=size), "CodeBlock"))

    def table(self, rows: list[list[str]], widths: list[int] | None = None) -> None:
        self.body.append(table(rows, widths))

    # -- Markdown -------------------------------------------------------------------------------

    def markdown(self, text: str, *, shift: int = 0, skip_h1: bool = False) -> None:
        """Renderiza Markdown (subconjunto usado en .claude/): títulos, listas, tablas, código y citas."""
        lines = text.replace("\r\n", "\n").split("\n")
        i = 0
        list_stack: list[tuple[int, str, int]] = []  # (indentación, tipo, numId)
        para_buf: list[str] = []

        def flush_para():
            if para_buf:
                self.para(" ".join(s.strip() for s in para_buf))
                para_buf.clear()

        while i < len(lines):
            line = lines[i]
            stripped = line.strip()

            if stripped.startswith("```"):
                flush_para()
                indent = len(line) - len(line.lstrip())
                block = []
                i += 1
                while i < len(lines) and not lines[i].strip().startswith("```"):
                    block.append(lines[i][indent:] if lines[i][:indent].strip() == "" else lines[i].lstrip())
                    i += 1
                self.code(block, size=14 if any(len(b) > 95 for b in block) else 16)
                i += 1
                continue

            if not stripped:
                flush_para()
                i += 1
                continue

            heading = re.match(r"^(#{1,6})\s+(.*)$", stripped)
            if heading and not line.startswith(" "):
                flush_para()
                list_stack.clear()
                level = len(heading.group(1))
                if not (skip_h1 and level == 1):
                    self.heading(level + shift, heading.group(2).strip())
                i += 1
                continue

            if stripped.startswith("|"):
                flush_para()
                rows = []
                while i < len(lines) and lines[i].strip().startswith("|"):
                    cells = [c.strip() for c in re.split(r"(?<!\\)\|", lines[i].strip())[1:-1]]
                    if not all(re.fullmatch(r":?-{2,}:?", c) for c in cells if c):
                        rows.append([c.replace("\\|", "|") for c in cells])
                    i += 1
                if rows:
                    self.table(rows)
                continue

            if stripped.startswith(">"):
                flush_para()
                quote = []
                while i < len(lines) and lines[i].strip().startswith(">"):
                    quote.append(lines[i].strip()[1:].strip())
                    i += 1
                self.para(" ".join(quote), "Cita")
                continue

            item = re.match(r"^(\s*)([-*]|\d+\.)\s+(.*)$", line)
            if item:
                flush_para()
                indent = len(item.group(1))
                kind = "ol" if item.group(2)[0].isdigit() else "ul"
                while list_stack and list_stack[-1][0] > indent:
                    list_stack.pop()
                if list_stack and list_stack[-1][0] == indent and list_stack[-1][1] != kind:
                    list_stack.pop()
                if not list_stack or list_stack[-1][0] < indent:
                    parent_num = next((n for _, k, n in reversed(list_stack) if k == "ol"), None)
                    if kind == "ol":
                        num_id = self.new_decimal_list()
                    else:
                        num_id = parent_num or BULLET_NUM_ID
                    list_stack.append((indent, kind, num_id))
                level = min(len(list_stack) - 1, 2)
                num_id = list_stack[-1][2]
                text_parts = [item.group(3)]
                i += 1
                # Líneas de continuación del mismo ítem
                while i < len(lines):
                    nxt = lines[i]
                    if not nxt.strip() or nxt.strip().startswith(("```", "|", ">")) or re.match(r"^\s*([-*]|\d+\.)\s+", nxt) \
                            or re.match(r"^#{1,6}\s", nxt.strip()):
                        break
                    if len(nxt) - len(nxt.lstrip()) <= indent and not nxt.startswith(" "):
                        break
                    text_parts.append(nxt.strip())
                    i += 1
                self.body.append(paragraph(inline(" ".join(text_parts)), "Prrafodelista", num=(num_id, level)))
                continue

            if list_stack and line.startswith(" "):
                # Párrafo indentado dentro de una lista: se muestra como texto normal
                para_buf.append(stripped)
                i += 1
                continue

            list_stack.clear()
            para_buf.append(stripped)
            i += 1
        flush_para()

    # -- Índice -------------------------------------------------------------------------------

    def toc_xml(self) -> str:
        out = [paragraph(run("Contenido", bold=True), "TtuloTDC")]
        for n, (level, text, name) in enumerate(self.toc):
            begin = ""
            if n == 0:
                begin = (f'<w:r><w:rPr>{ARIAL}</w:rPr><w:fldChar w:fldCharType="begin"/></w:r>'
                         f'<w:r><w:rPr>{ARIAL}</w:rPr><w:instrText xml:space="preserve"> TOC \\o "1-2" \\h \\z \\u </w:instrText></w:r>'
                         f'<w:r><w:rPr>{ARIAL}</w:rPr><w:fldChar w:fldCharType="separate"/></w:r>')
            label = inline(text).replace("<w:rPr>", '<w:rPr><w:rStyle w:val="Hipervnculo"/>')
            label = label.replace('<w:rStyle w:val="Hipervnculo"/><w:rStyle w:val="InlineCode"/>', '<w:rStyle w:val="InlineCode"/>')
            page = (f'<w:r><w:rPr>{ARIAL}<w:webHidden/></w:rPr><w:tab/></w:r>'
                    f'<w:r><w:rPr>{ARIAL}<w:webHidden/></w:rPr><w:fldChar w:fldCharType="begin"/></w:r>'
                    f'<w:r><w:rPr>{ARIAL}<w:webHidden/></w:rPr><w:instrText xml:space="preserve"> PAGEREF {name} \\h </w:instrText></w:r>'
                    f'<w:r><w:rPr>{ARIAL}<w:webHidden/></w:rPr><w:fldChar w:fldCharType="separate"/></w:r>'
                    f'<w:r><w:rPr>{ARIAL}<w:webHidden/></w:rPr><w:t>-</w:t></w:r>'
                    f'<w:r><w:rPr>{ARIAL}<w:webHidden/></w:rPr><w:fldChar w:fldCharType="end"/></w:r>')
            out.append(f'<w:p><w:pPr><w:pStyle w:val="TDC{level}"/><w:rPr>{ARIAL}</w:rPr></w:pPr>{begin}'
                       f'<w:hyperlink w:anchor="{name}" w:history="1">{label}{page}</w:hyperlink></w:p>')
        out.append(f'<w:p><w:pPr><w:rPr>{ARIAL}</w:rPr></w:pPr><w:r><w:rPr>{ARIAL}</w:rPr><w:fldChar w:fldCharType="end"/></w:r></w:p>')
        return "".join(out)


# ---------------------------------------------------------------------------------------------
# Lectura de fuentes
# ---------------------------------------------------------------------------------------------

def split_frontmatter(text: str) -> tuple[dict[str, object], str]:
    match = re.match(r"^---\n(.*?)\n---\n?(.*)$", text.replace("\r\n", "\n"), re.S)
    if not match:
        return {}, text
    meta: dict[str, object] = {}
    current_list: list[str] | None = None
    for line in match.group(1).split("\n"):
        list_item = re.match(r"^\s+-\s+(.*)$", line)
        if list_item and current_list is not None:
            current_list.append(list_item.group(1).strip().strip('"'))
            continue
        key_value = re.match(r"^(\w[\w-]*):\s*(.*)$", line)
        if key_value:
            key, value = key_value.groups()
            if value:
                meta[key] = value.strip().strip('"')
                current_list = None
            else:
                current_list = []
                meta[key] = current_list
    return meta, match.group(2)


def first_h1(text: str) -> str | None:
    match = re.search(r"^#\s+(.*)$", text, re.M)
    return match.group(1).strip() if match else None


def ordered_files(folder: Path, preferred: list[str], pattern: str) -> list[Path]:
    found = {p.name if p.is_file() else p.name: p for p in folder.glob(pattern)}
    ordered = [found.pop(name) for name in preferred if name in found]
    return ordered + [found[k] for k in sorted(found)]


def git_commit(repo: Path) -> str:
    try:
        result = subprocess.run(["git", "rev-parse", "--short", "HEAD"], cwd=repo, capture_output=True, text=True, timeout=10)
        return result.stdout.strip() if result.returncode == 0 else "sin commits"
    except (OSError, subprocess.SubprocessError):
        return "desconocido"


# ---------------------------------------------------------------------------------------------
# Secciones del documento
# ---------------------------------------------------------------------------------------------

def build_content(repo: Path, b: Builder) -> None:
    claude = repo / ".claude"

    # 1. CLAUDE.md
    b.heading(1, "1. Guía principal (`.claude/CLAUDE.md`)")
    b.markdown((claude / "CLAUDE.md").read_text(encoding="utf-8"), skip_h1=True)

    # 2. Microservicio de ejemplo
    readme = repo / SERVICE_DIR / "README.md"
    b.heading(1, f"2. Microservicio de ejemplo (`{SERVICE_DIR}/`)")
    b.para(INTRO_SERVICE)
    if readme.exists():
        b.markdown(readme.read_text(encoding="utf-8"), skip_h1=True)

    # 3. Reglas
    b.heading(1, "3. Reglas (`.claude/rules/`)")
    b.para(INTRO_RULES)
    for path in ordered_files(claude / "rules", RULES_ORDER, "*.md"):
        meta, body = split_frontmatter(path.read_text(encoding="utf-8"))
        paths = meta.get("paths")
        applies = ", ".join(f"`{p}`" for p in paths) if isinstance(paths, list) and paths else "Siempre (todo el repositorio)"
        b.heading(2, first_h1(body) or path.stem)
        b.table([["Propiedad", "Valor"], ["Archivo", f"`.claude/rules/{path.name}`"], ["Aplica a", applies]], [2200, 7106])
        b.markdown(body, shift=1, skip_h1=True)

    # 4. Subagentes
    b.heading(1, "4. Subagentes (`.claude/agents/`)")
    b.para(INTRO_AGENTS)
    for path in ordered_files(claude / "agents", AGENTS_ORDER, "*.md"):
        meta, body = split_frontmatter(path.read_text(encoding="utf-8"))
        b.heading(2, f"@{meta.get('name', path.stem)}")
        b.table([
            ["Propiedad", "Valor"],
            ["Archivo", f"`.claude/agents/{path.name}`"],
            ["Descripción", str(meta.get("description", ""))],
            ["Herramientas", str(meta.get("tools", "Todas (heredadas)"))],
            ["Modelo", str(meta.get("model", "heredado"))],
        ], [2200, 7106])
        b.markdown(body, shift=0, skip_h1=True)

    # 5. Skills
    b.heading(1, "5. Skills (`.claude/skills/`)")
    b.para(INTRO_SKILLS)
    skill_dirs = [p for p in ordered_files(claude / "skills", SKILLS_ORDER, "*") if (p / "SKILL.md").exists()]
    for folder in skill_dirs:
        meta, body = split_frontmatter((folder / "SKILL.md").read_text(encoding="utf-8"))
        name = meta.get("name", folder.name)
        title = first_h1(body)
        b.heading(2, f"/{name} — {title}" if title else f"/{name}")
        extra = sorted(p.name for p in folder.iterdir() if p.is_file() and p.name != "SKILL.md")
        rows = [["Propiedad", "Valor"], ["Archivo", f"`.claude/skills/{folder.name}/SKILL.md`"],
                ["Descripción", str(meta.get("description", ""))]]
        if extra:
            rows.append(["Archivos de apoyo", ", ".join(f"`{e}`" for e in extra)])
        b.table(rows, [2200, 7106])
        b.markdown(body, shift=1, skip_h1=True)
        for name_extra in extra:
            if name_extra.endswith(".md"):
                b.heading(3, f"Archivo de apoyo: `{name_extra}`")
                b.code((folder / name_extra).read_text(encoding="utf-8").rstrip("\n").split("\n"))

    # 6. Permisos y hooks
    settings_path = claude / "settings.json"
    settings_raw = settings_path.read_text(encoding="utf-8")
    settings = json.loads(settings_raw)
    b.heading(1, "6. Permisos y hooks (`.claude/settings.json`)")
    b.para(INTRO_SETTINGS)
    b.heading(2, "Cómo se evalúan los permisos")
    b.bullets(PERMISSION_EVALUATION)
    permissions = settings.get("permissions", {})
    for kind in ("allow", "ask", "deny"):
        rules = list(permissions.get(kind, []))
        b.heading(2, PERMISSION_TITLES[kind])
        rows = [["Categoría", "Reglas", PERMISSION_THIRD_COLUMN[kind]]]
        for category, motive, predicate in PERMISSION_CATEGORIES[kind]:
            matched = [r for r in rules if predicate(r)]
            if matched:
                rules = [r for r in rules if r not in matched]
                rows.append([category, ", ".join(f"`{r}`" for r in matched), motive])
        if rules:
            rows.append(["Otras (sin categoría)", ", ".join(f"`{r}`" for r in rules),
                         "Pendiente de describir en `PERMISSION_CATEGORIES` de `docs/ai/generar-ia-backend.py`."])
        b.table(rows, [2300, 4300, 2706])

    b.heading(2, "Hooks automáticos")
    b.para(HOOKS_INTRO)
    hook_rows = [["Evento", "Herramientas", "Script", "Qué valida"]]
    for event, entries in settings.get("hooks", {}).items():
        label = {"PreToolUse": "PreToolUse (antes)", "PostToolUse": "PostToolUse (después)"}.get(event, event)
        for entry in entries:
            for hook in entry.get("hooks", []):
                script = re.sub(r'^"?\$CLAUDE_PROJECT_DIR"?/', "", hook.get("command", ""))
                description = HOOK_DESCRIPTIONS.get(Path(script).name, "Pendiente de describir en `HOOK_DESCRIPTIONS`.")
                hook_rows.append([label, entry.get("matcher", "*").replace("|", ", "), f"`{script}`", description])
    b.table(hook_rows, [1700, 1300, 2300, 4006])
    b.heading(2, "Requisitos y observaciones")
    b.bullets(HOOK_OBSERVATIONS)
    b.heading(2, "Contenido completo de settings.json")
    b.code(settings_raw.rstrip("\n").split("\n"))


# ---------------------------------------------------------------------------------------------
# Ensamblado del .docx
# ---------------------------------------------------------------------------------------------

def spanish_date(day: dt.date) -> str:
    return f"{day.day} de {MONTHS[day.month - 1]} de {day.year}"


def rebuild_numbering(numbering_xml: str, decimal_lists: int) -> str:
    numbering_xml = re.sub(r"<w:num w:numId=\"\d+\"[^>]*>.*?</w:num>", "", numbering_xml, flags=re.S)
    nums = [f'<w:num w:numId="{BULLET_NUM_ID}"><w:abstractNumId w:val="0"/></w:num>']
    for n in range(decimal_lists):
        nums.append(f'<w:num w:numId="{2 + n}"><w:abstractNumId w:val="{DECIMAL_ABSTRACT_ID}"/>'
                    '<w:lvlOverride w:ilvl="0"><w:startOverride w:val="1"/></w:lvlOverride></w:num>')
    anchor = "<w:numIdMacAtCleanup" if "<w:numIdMacAtCleanup" in numbering_xml else "</w:numbering>"
    return numbering_xml.replace(anchor, "".join(nums) + anchor, 1)


def enable_update_fields(settings_xml: str) -> str:
    if "<w:updateFields" in settings_xml:
        return settings_xml
    return re.sub(r"(<w:zoom [^>]*/>)", r'\1<w:updateFields w:val="true"/>', settings_xml, count=1)


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__.split("\n\n")[0])
    parser.add_argument("--repo", type=Path, default=Path(__file__).resolve().parents[2], help="Raíz del repositorio backend/")
    parser.add_argument("--plantilla", type=Path, help="Plantilla .docx de estilos (por defecto, la salida existente)")
    parser.add_argument("-o", "--output", type=Path, help="Ruta de salida (por defecto docs/ia-backend.docx)")
    args = parser.parse_args()

    repo = args.repo.resolve()
    output = (args.output or repo / "docs" / "ia-backend.docx").resolve()
    template = (args.plantilla or output).resolve()
    if not template.exists():
        print(f"No existe la plantilla de estilos: {template}", file=sys.stderr)
        return 1

    with zipfile.ZipFile(template) as zin:
        parts = {name: zin.read(name) for name in zin.namelist() if not name.endswith("/")}
    document = parts["word/document.xml"].decode("utf-8")
    head = document[:document.index("<w:body>") + len("<w:body>")]
    sect = re.search(r"<w:sectPr\b.*?</w:sectPr>", document[document.rindex("<w:sectPr"):], re.S).group(0)

    builder = Builder()
    build_content(repo, builder)

    today = dt.date.today()
    commit = git_commit(repo)
    commit_text = f"commit `{commit}`" if commit not in ("sin commits", "desconocido") else f"{commit} en Git"
    front = [
        paragraph(run("Guía de Arquitectura y Desarrollo — Microservicio Backend Java 25"), "Ttulo"),
        paragraph(run("Documentación técnica de la arquitectura del backend y de la configuración de Claude Code "
                      "(guía, reglas, subagentes, skills, permisos y hooks)."), "Subttulo"),
        paragraph(inline(f"Generado el {spanish_date(today)} a partir de `.claude/CLAUDE.md`, `{SERVICE_DIR}/README.md` y la "
                         f"carpeta `.claude/` del repositorio ({commit_text}) con "
                         "`docs/ai/generar-ia-backend.py`."), "DocumentMeta"),
        builder.toc_xml(),
    ]
    parts["word/document.xml"] = (head + "".join(front) + "".join(builder.body) + sect + "</w:body></w:document>").encode("utf-8")
    parts["word/numbering.xml"] = rebuild_numbering(parts["word/numbering.xml"].decode("utf-8"), builder.decimal_lists).encode("utf-8")
    parts["word/settings.xml"] = enable_update_fields(parts["word/settings.xml"].decode("utf-8")).encode("utf-8")
    if "docProps/core.xml" in parts:
        stamp = dt.datetime.now(dt.timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ")
        core = re.sub(r"(<dcterms:modified[^>]*>)[^<]*(</dcterms:modified>)", rf"\g<1>{stamp}\g<2>",
                      parts["docProps/core.xml"].decode("utf-8"))
        parts["docProps/core.xml"] = core.encode("utf-8")

    tmp = output.with_suffix(".tmp.docx")
    with zipfile.ZipFile(tmp, "w", zipfile.ZIP_DEFLATED) as zout:
        order = ["[Content_Types].xml"] + [n for n in parts if n != "[Content_Types].xml"]
        for name in order:
            zout.writestr(name, parts[name])
    tmp.replace(output)
    print(f"Documento generado: {output} ({len(builder.toc)} entradas de índice, {builder.decimal_lists} listas numeradas)")
    return 0


if __name__ == "__main__":
    sys.exit(main())
