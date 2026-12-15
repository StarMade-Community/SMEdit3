#!/usr/bin/env python3
"""Replace fully qualified type names in Java code with imports.

    java.util.Set<String> s = new java.util.HashSet<>();
becomes
    import java.util.HashSet;
    import java.util.Set;
    ...
    Set<String> s = new HashSet<>();

Only code is touched: comments, string/char literals and text blocks are left
alone. A name is left qualified whenever shortening it could change what it
refers to, i.e. when its simple name is
  - declared as a type in the file (e.g. a nested class called String),
  - already imported from a different package,
  - the name of another class in the same package,
  - used unqualified elsewhere in the file without a matching import
    (so it already resolves to something else: java.lang, a wildcard, ...),
  - shared by two different qualified names in the same file.

Usage:
  fix_fqn_imports.py [--check] [--src-root DIR ...] FILE.java ...
Exit status: 0 nothing to do, 1 files changed (or would change with --check).
"""

import argparse
import os
import re
import sys

# First package segment of names we are willing to rewrite. Keeps us from
# mistaking field chains such as `foo.bar.Baz` for package names.
PACKAGE_ROOTS = {"java", "javax", "jdk", "org", "com", "net", "smc"}

DEFAULT_SRC_ROOTS = ["src/main/java", "src/test/java"]

IDENT = r"[A-Za-z_$][\w$]*"
FQN_RE = re.compile(
    r"(?<![\w$.])"                                  # not part of a longer chain
    r"((?:[a-z_][a-z0-9_]*\.){2,})"                 # package: >= 2 lowercase segments
    r"([A-Z][\w$]*)"                                # top level type
)
TYPE_DECL_RE = re.compile(r"\b(?:class|interface|enum|record|@interface)\s+(" + IDENT + r")")
TYPE_PARAM_RE = re.compile(r"[<,]\s*([A-Z]\w*)\s*(?=extends\b|[,>])")
IMPORT_RE = re.compile(r"^import\s+(static\s+)?([\w.]+(?:\.\*)?)\s*;", re.M)
PACKAGE_RE = re.compile(r"^package\s+([\w.]+)\s*;", re.M)


def code_mask(src):
    """Return a copy of src with comments and literals blanked to spaces
    (newlines kept), so offsets line up with the original."""
    out = list(src)
    i, n = 0, len(src)

    def blank(a, b):
        for k in range(a, b):
            if out[k] != "\n":
                out[k] = " "

    while i < n:
        c = src[i]
        if src.startswith("//", i):
            j = src.find("\n", i)
            j = n if j < 0 else j
            blank(i, j)
            i = j
        elif src.startswith("/*", i):
            j = src.find("*/", i + 2)
            j = n if j < 0 else j + 2
            blank(i, j)
            i = j
        elif src.startswith('"""', i):
            j = i + 3
            while j < n and not src.startswith('"""', j):
                j += 2 if src[j] == "\\" else 1
            j = min(n, j + 3)
            blank(i, j)
            i = j
        elif c == '"' or c == "'":
            j = i + 1
            while j < n and src[j] != c and src[j] != "\n":
                j += 2 if src[j] == "\\" else 1
            j = min(n, j + 1)
            blank(i, j)
            i = j
        else:
            i += 1
    return "".join(out)


def package_classes(src_roots, package):
    names = set()
    rel = package.replace(".", os.sep)
    for root in src_roots:
        d = os.path.join(root, rel)
        if os.path.isdir(d):
            for f in os.listdir(d):
                if f.endswith(".java"):
                    names.add(f[:-5])
    return names


def fix_source(src, src_roots):
    code = code_mask(src)

    m = PACKAGE_RE.search(code)
    package = m.group(1) if m else ""

    imports = {}  # simple name -> fqn (single type, non static)
    import_spans = []
    for im in IMPORT_RE.finditer(code):
        import_spans.append((im.start(), im.end()))
        if not im.group(1) and not im.group(2).endswith(".*"):
            fq = im.group(2)
            imports[fq.rsplit(".", 1)[1]] = fq

    def in_header(pos):
        return any(a <= pos < b for a, b in import_spans) or (m and m.start() <= pos < m.end())

    # Collect candidate occurrences.
    occ = []  # (start, end_of_package_prefix, pkg, simple)
    for fm in FQN_RE.finditer(code):
        pkg = fm.group(1)[:-1]
        if pkg.split(".", 1)[0] not in PACKAGE_ROOTS or in_header(fm.start()):
            continue
        occ.append((fm.start(), fm.start(2), pkg, fm.group(2)))
    if not occ:
        return src

    declared = set(TYPE_DECL_RE.findall(code)) | set(TYPE_PARAM_RE.findall(code))
    same_pkg = package_classes(src_roots, package) if package else set()

    by_simple = {}
    for _, _, pkg, simple in occ:
        by_simple.setdefault(simple, set()).add(pkg + "." + simple)

    # Unqualified uses of each simple name (outside imports and the FQNs themselves).
    fqn_positions = {s2 for _, s2, _, _ in occ}
    bare_uses = set()
    for bm in re.finditer(r"(?<![\w$.])([A-Z][\w$]*)\b", code):
        if bm.start() in fqn_positions or in_header(bm.start()):
            continue
        bare_uses.add(bm.group(1))

    allowed = {}  # simple -> (fqn, needs_import)
    for simple, fqns in by_simple.items():
        if len(fqns) != 1 or simple in declared:
            continue
        fqn = next(iter(fqns))
        pkg = fqn.rsplit(".", 1)[0]
        if simple in imports:
            if imports[simple] == fqn:
                allowed[simple] = (fqn, False)
            continue
        if pkg == package:
            allowed[simple] = (fqn, False)
            continue
        if simple in same_pkg:
            continue
        if pkg == "java.lang":
            allowed[simple] = (fqn, False)
            continue
        if simple in bare_uses:
            continue
        allowed[simple] = (fqn, True)

    if not allowed:
        return src

    # Rewrite from the end so offsets stay valid.
    out = src
    for start, type_start, pkg, simple in sorted(occ, reverse=True):
        if simple in allowed and allowed[simple][0] == pkg + "." + simple:
            out = out[:start] + out[type_start:]

    new_imports = sorted(fqn for fqn, need in allowed.values() if need)
    if new_imports:
        out = add_imports(out, new_imports)
    return out


def add_imports(src, fqns):
    code = code_mask(src)
    lines = src.split("\n")
    code_lines = code.split("\n")
    import_idx = [i for i, l in enumerate(code_lines)
                  if l.startswith("import ") and not l.startswith("import static ")]
    if not import_idx:
        static_idx = [i for i, l in enumerate(code_lines) if l.startswith("import static ")]
        if static_idx:
            at = static_idx[-1] + 1
            lines[at:at] = [""] + ["import %s;" % f for f in fqns]
        else:
            pkg = next((i for i, l in enumerate(code_lines) if l.startswith("package ")), None)
            at = 0 if pkg is None else pkg + 1
            block = ["import %s;" % f for f in fqns]
            if pkg is not None:
                block.insert(0, "")
            if at >= len(lines) or lines[at].strip():
                block.append("")
            lines[at:at] = block
        return "\n".join(lines)

    # Imports are grouped by first package segment (java / javax / org / smc ...),
    # groups separated by a blank line. Insert sorted within the matching group,
    # or start a new group in root order.
    for f in fqns:
        root = f.split(".", 1)[0]
        code_lines = code_mask("\n".join(lines)).split("\n")
        idx = [(i, code_lines[i][len("import "):].strip().rstrip(";").strip())
               for i, l in enumerate(code_lines)
               if l.startswith("import ") and not l.startswith("import static ")]
        group = [(i, n) for i, n in idx if n.split(".", 1)[0] == root]
        if group:
            after = [i for i, n in group if n > f]
            lines.insert(after[0] if after else group[-1][0] + 1, "import %s;" % f)
            continue
        later = [i for i, n in idx if n.split(".", 1)[0] > root]
        if later:
            lines[later[0]:later[0]] = ["import %s;" % f, ""]
        else:
            at = idx[-1][0] + 1
            lines[at:at] = ["", "import %s;" % f]
    return "\n".join(lines)


def main():
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("--check", action="store_true", help="report files that would change, do not write")
    ap.add_argument("--src-root", action="append", help="source roots used to find same-package classes")
    ap.add_argument("files", nargs="+")
    args = ap.parse_args()
    roots = args.src_root or DEFAULT_SRC_ROOTS

    changed = []
    for path in args.files:
        if not path.endswith(".java") or not os.path.isfile(path):
            continue
        with open(path, encoding="utf-8", newline="") as fh:
            src = fh.read()
        fixed = fix_source(src, roots)
        if fixed != src:
            changed.append(path)
            if not args.check:
                with open(path, "w", encoding="utf-8", newline="") as fh:
                    fh.write(fixed)
    for p in changed:
        print(("would fix: " if args.check else "fixed: ") + p)
    return 1 if changed else 0


if __name__ == "__main__":
    sys.exit(main())
