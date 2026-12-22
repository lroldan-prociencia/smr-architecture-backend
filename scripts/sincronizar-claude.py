"""Sincroniza la configuración de Claude Code de smr-architecture con los repositorios de cada microservicio.

smr-architecture/.claude es la fuente única. Para cada repositorio de sincronizar-claude.json:

1. Copia sin cambios la parte común (reglas por capa, agentes, hooks, settings.json y skills de servicio).
2. Genera versiones recortadas de las reglas globales:
   - rules/adr-resumen.md: solo los ADR y las decisiones pendientes del módulo;
   - rules/glosario.md: la sección transversal y la del módulo;
   - rules/mapa-contextos.md: solo las filas de los contextos con los que se relaciona.
3. No toca el CLAUDE.md del repositorio (es propio de cada servicio) ni settings.local.json.

No hace commit ni push: después revisa cada repositorio con `git status` y `git diff`.

Uso (desde la raíz de smr-architecture):
    python scripts/sincronizar-claude.py                  # todos los repositorios
    python scripts/sincronizar-claude.py smr-audit-monitoring
    python scripts/sincronizar-claude.py --dry-run        # solo muestra qué cambiaría
"""

from __future__ import annotations

import argparse
import json
import re
import stat
import subprocess
import sys
from pathlib import Path

RAIZ_SMR = Path(__file__).resolve().parent.parent
CLAUDE_SMR = RAIZ_SMR / ".claude"
CONFIG = Path(__file__).with_suffix(".json")

GENERADOS = ("rules/adr-resumen.md", "rules/glosario.md", "rules/mapa-contextos.md")
PROPIOS = ("CLAUDE.md", "settings.local.json")


class ErrorConfig(Exception):
    """Algo de la configuración ya no existe en la fuente (ADR, sección o contexto renombrado)."""


def aviso_generado(origen: str) -> str:
    return (
        f"<!-- Generado por smr-architecture/scripts/sincronizar-claude.py desde smr-architecture/.claude/{origen}. "
        "No editar aquí: los cambios se hacen en smr-architecture y se vuelve a sincronizar. -->\n\n"
    )


def leer(ruta: Path) -> list[str]:
    return ruta.read_text(encoding="utf-8").splitlines(keepends=True)


# --- Recortes -----------------------------------------------------------------------------------------------


def recortar_adr(lineas: list[str], adr: list[str], pendientes: list[str], modulo: str) -> str:
    """Conserva la cabecera y la tabla filtrada, cambia la regla de actualización y filtra las pendientes."""
    salida: list[str] = []
    encontrados: set[str] = set()
    i = 0
    # Cabecera y tabla hasta "## Regla de Actualización"
    while i < len(lineas) and not lineas[i].startswith("## Regla de Actualización"):
        linea = lineas[i]
        fila = re.match(r"\|\s*\*\*(ADR-\d{3})\*\*", linea)
        if fila:
            if fila.group(1) in adr:
                encontrados.add(fila.group(1))
                salida.append(linea)
        else:
            salida.append(linea)
        i += 1
    faltan = sorted(set(adr) - encontrados)
    if faltan:
        raise ErrorConfig(f"ADR que no están en adr-resumen.md: {', '.join(faltan)}")

    salida.append(
        "## Regla de Actualización\n\n"
        f"- Esta tabla es un recorte para {modulo}: solo los ADR que le aplican. La tabla completa y los documentos "
        "de `docs/adr/` están en el repositorio central `smr-architecture`.\n"
        "- Las decisiones nuevas se registran en `smr-architecture` con `/crear-adr` y llegan aquí al volver a sincronizar "
        "(`python scripts/sincronizar-claude.py`). Si una implementación necesita un ADR que no está en esta tabla, "
        "consúltalo en `smr-architecture`.\n\n"
    )

    # Saltar hasta "## Decisiones Pendientes"
    while i < len(lineas) and not lineas[i].startswith("## Decisiones Pendientes"):
        i += 1
    if i == len(lineas):
        raise ErrorConfig("adr-resumen.md no tiene la sección «## Decisiones Pendientes»")
    salida.append(lineas[i])
    i += 1

    # Agrupar viñetas de primer nivel (empiezan con "- " en la columna 0)
    bloques: list[list[str]] = []
    previo: list[str] = []
    for linea in lineas[i:]:
        if linea.startswith("- "):
            bloques.append([linea])
        elif bloques:
            bloques[-1].append(linea)
        else:
            previo.append(linea)
    salida.extend(previo)

    usados: set[str] = set()
    for bloque in bloques:
        titulo = bloque[0][2:].lstrip("*")
        coincide = next((p for p in pendientes if titulo.startswith(p)), None)
        if coincide:
            usados.add(coincide)
            salida.extend(bloque)
    faltan = [p for p in pendientes if p not in usados]
    if faltan:
        raise ErrorConfig(f"Decisiones pendientes que no están en adr-resumen.md: {', '.join(faltan)}")
    if not salida[-1].endswith("\n"):
        salida.append("\n")
    return "".join(salida)


def recortar_glosario(lineas: list[str], secciones: list[str], modulo: str) -> str:
    """Conserva todo salvo las subsecciones «### 1.x» que no son del módulo."""
    salida: list[str] = []
    encontradas: set[str] = set()
    conservar = True
    for linea in lineas:
        sub = re.match(r"###\s+(\d+\.\d+)\b", linea)
        if sub and sub.group(1).startswith("1."):
            conservar = sub.group(1) in secciones
            if conservar:
                encontradas.add(sub.group(1))
        elif linea.startswith("## "):
            conservar = True
            if linea.startswith("## 1."):
                salida.append(linea)
                salida.append(
                    f"\n> Recorte para {modulo}: solo los términos transversales y los del módulo. "
                    "El glosario completo está en `smr-architecture`; los términos nuevos se agregan allí.\n"
                )
                continue
        if conservar:
            salida.append(linea)
    faltan = sorted(set(secciones) - encontradas)
    if faltan:
        raise ErrorConfig(f"Secciones del glosario que no existen: {', '.join(faltan)}")
    return "".join(salida)


def recortar_mapa(lineas: list[str], contextos: list[str], modulo: str) -> str:
    """Conserva todo salvo las filas de la tabla de §2 de contextos no relacionados."""
    salida: list[str] = []
    encontrados: set[str] = set()
    en_tabla_2 = False
    for linea in lineas:
        if linea.startswith("## "):
            en_tabla_2 = linea.startswith("## 2.")
            salida.append(linea)
            if en_tabla_2:
                salida.append(
                    f"\n> Recorte para {modulo}: solo su fila y las de los contextos con los que se relaciona. "
                    "El mapa completo está en `smr-architecture`.\n"
                )
            continue
        es_fila = en_tabla_2 and linea.startswith("|")
        es_cabecera = es_fila and (linea.startswith("| Servicio") or linea.startswith("| :"))
        if es_fila and not es_cabecera:
            primera = linea.split("|")[1]
            nombre = next((c for c in contextos if c in primera), None)
            if nombre is None:
                continue
            encontrados.add(nombre)
        salida.append(linea)
    faltan = [c for c in contextos if c not in encontrados]
    if faltan:
        raise ErrorConfig(f"Contextos que no están en mapa-contextos.md: {', '.join(faltan)}")
    return "".join(salida)


# --- Escritura ----------------------------------------------------------------------------------------------


def archivos_comunes(comunes: list[str]) -> dict[str, Path]:
    """Ruta relativa en .claude -> archivo fuente, expandiendo carpetas."""
    resultado: dict[str, Path] = {}
    for entrada in comunes:
        fuente = CLAUDE_SMR / entrada
        if fuente.is_dir():
            for archivo in sorted(fuente.rglob("*")):
                if archivo.is_file() and "__pycache__" not in archivo.parts:
                    resultado[archivo.relative_to(CLAUDE_SMR).as_posix()] = archivo
        elif fuente.is_file():
            resultado[entrada] = fuente
        else:
            raise ErrorConfig(f"No existe smr-architecture/.claude/{entrada}")
    return resultado


def escribir(destino: Path, contenido: bytes, relativo: str, simular: bool, cambios: list[str]) -> None:
    if destino.exists() and destino.read_bytes() == contenido:
        return
    estado = "actualizado" if destino.exists() else "nuevo"
    cambios.append(f"  {estado:<12} .claude/{relativo}")
    if not simular:
        destino.parent.mkdir(parents=True, exist_ok=True)
        destino.write_bytes(contenido)


def asegurar_ejecutable(repo: Path, destino: Path, simular: bool) -> None:
    """Los hooks .sh deben quedar ejecutables en disco y en el índice de Git (100755).

    En Windows (core.filemode=false) el permiso solo existe en el índice: si queda en 100644,
    Claude Code no puede ejecutar el hook y el comando pasa sin validación.
    """
    relativo = destino.relative_to(repo).as_posix()
    if simular or not destino.exists():
        return
    destino.chmod(destino.stat().st_mode | stat.S_IXUSR | stat.S_IXGRP | stat.S_IXOTH)
    indice = subprocess.run(
        ["git", "-C", str(repo), "ls-files", "-s", "--", relativo], capture_output=True, text=True, check=False
    ).stdout.split()
    if not indice:
        print(f"  AVISO: {relativo} es nuevo; agrégalo con `git add --chmod=+x {relativo}`.")
    elif indice[0] != "100755":
        subprocess.run(["git", "-C", str(repo), "update-index", "--chmod=+x", "--", relativo], check=True)
        print(f"  permiso      {relativo} marcado como ejecutable (100755) en el índice.")


def sincronizar(nombre: str, conf: dict, comunes: dict[str, Path], base: Path, simular: bool) -> bool:
    repo = (base / nombre).resolve()
    print(f"\n== {nombre} ({repo})")
    if not (repo / ".git").exists():
        print("  ERROR: no existe o no es un repositorio Git; se omite.")
        return False

    claude = repo / ".claude"
    modulo = conf["modulo"]
    try:
        generados = {
            "rules/adr-resumen.md": recortar_adr(
                leer(CLAUDE_SMR / "rules/adr-resumen.md"), conf["adr"], conf["pendientes"], modulo
            ),
            "rules/glosario.md": recortar_glosario(leer(CLAUDE_SMR / "rules/glosario.md"), conf["glosario"], modulo),
            "rules/mapa-contextos.md": recortar_mapa(
                leer(CLAUDE_SMR / "rules/mapa-contextos.md"), conf["contextos"], modulo
            ),
        }
    except ErrorConfig as error:
        print(f"  ERROR: {error}. Corrige scripts/sincronizar-claude.json; no se cambió nada.")
        return False

    cambios: list[str] = []
    for relativo, fuente in comunes.items():
        escribir(claude / relativo, fuente.read_bytes(), relativo, simular, cambios)
    for relativo, texto in generados.items():
        contenido = (aviso_generado(relativo) + texto).encode("utf-8")
        escribir(claude / relativo, contenido, relativo, simular, cambios)

    print("\n".join(cambios) if cambios else "  Sin cambios.")
    for relativo in comunes:
        if relativo.endswith(".sh"):
            asegurar_ejecutable(repo, claude / relativo, simular)

    # Archivos del repositorio que ya no vienen de smr-architecture (se avisan, no se borran)
    conocidos = set(comunes) | set(GENERADOS) | set(PROPIOS)
    if claude.exists():
        sobran = [
            a.relative_to(claude).as_posix()
            for a in sorted(claude.rglob("*"))
            if a.is_file() and a.relative_to(claude).as_posix() not in conocidos
        ]
        for relativo in sobran:
            print(f"  AVISO: .claude/{relativo} no viene de smr-architecture (bórralo si ya no se usa).")
    if not (claude / "CLAUDE.md").exists():
        print("  AVISO: falta .claude/CLAUDE.md propio del servicio.")
    return True


def main() -> int:
    parser = argparse.ArgumentParser(description="Sincroniza smr-architecture/.claude con los repositorios de cada microservicio.")
    parser.add_argument("repositorios", nargs="*", help="Repositorios a sincronizar (por defecto, todos).")
    parser.add_argument("--dry-run", action="store_true", help="Muestra qué cambiaría sin escribir nada.")
    args = parser.parse_args()

    config = json.loads(CONFIG.read_text(encoding="utf-8"))
    base = (RAIZ_SMR / config["baseDir"]).resolve()
    repos = config["repositorios"]
    elegidos = args.repositorios or list(repos)
    desconocidos = [r for r in elegidos if r not in repos]
    if desconocidos:
        print(f"Repositorios no configurados: {', '.join(desconocidos)}", file=sys.stderr)
        return 2

    try:
        comunes = archivos_comunes(config["comunes"])
    except ErrorConfig as error:
        print(f"ERROR: {error}", file=sys.stderr)
        return 2

    if args.dry_run:
        print("Simulación: no se escribe nada.")
    ok = all([sincronizar(nombre, repos[nombre], comunes, base, args.dry_run) for nombre in elegidos])
    print("\nRevisa cada repositorio con `git status` y `git diff` antes de hacer commit.")
    return 0 if ok else 1


if __name__ == "__main__":
    sys.exit(main())
