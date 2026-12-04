import ast
import hashlib
from pathlib import Path


def analyze(path, function=None, root=None):
    path = Path(path).resolve()
    source = path.read_text(encoding="utf-8-sig")
    name = path.relative_to(Path(root).resolve()).as_posix() if root else path.name
    digest = hashlib.sha256(source.encode()).hexdigest()
    graph = dict(schema_version="1.0", analysis_id=hashlib.sha256((name + digest).encode()).hexdigest(),
                 sources=[dict(file=name, sha256=digest)], functions=[], nodes=[], edges=[], diagnostics=[])

    def discover(body, prefix=""):
        for item in body:
            if isinstance(item, (ast.FunctionDef, ast.AsyncFunctionDef, ast.ClassDef)):
                qualified = prefix + item.name
                if not isinstance(item, ast.ClassDef) and (function is None or qualified == function):
                    build(item, qualified)
                discover(item.body, qualified + ("." if isinstance(item, ast.ClassDef) else ".<locals>."))

    def build(fn, qualified):
        base = name + ":" + qualified
        nodes, edges = graph["nodes"], graph["edges"]
        def node(item, kind):
            local = f"{kind}:{item.lineno}:{item.col_offset}"
            ident = base + ":" + local
            nodes.append(dict(id=ident, operation_id=local, function=qualified, kind=kind,
                              source=dict(file=name, line=item.lineno, column=item.col_offset,
                                          end_line=item.end_lineno, end_column=item.end_col_offset),
                              text=ast.get_source_segment(source, item)))
            return ident
        def edge(a, b, category="next"):
            edges.append(dict(source=a, target=b, category=category))
        entry, exit_ = node(fn, "entry"), node(fn, "exit")
        graph["functions"].append(dict(name=qualified, file=name, entry=entry, exit=exit_))
        def diagnostic(item, message):
            graph["diagnostics"].append(dict(function=qualified, line=item.lineno, construct=type(item).__name__, message=message))
        def block(body, successor, loop=None):
            current = successor
            for item in reversed(body):
                kind = type(item).__name__
                ident = node(item, kind)
                if isinstance(item, ast.If):
                    edge(ident, block(item.body, current, loop), "true")
                    edge(ident, block(item.orelse, current, loop), "false")
                elif isinstance(item, (ast.For, ast.While)):
                    exhausted = block(item.orelse, current, loop)
                    edge(ident, block(item.body, ident, (current, ident)), "iterate" if isinstance(item, ast.For) else "true")
                    edge(ident, exhausted, "exhausted" if isinstance(item, ast.For) else "false")
                elif isinstance(item, ast.Return):
                    edge(ident, exit_, "return")
                elif isinstance(item, ast.Break):
                    if loop: edge(ident, loop[0], "break")
                    else: diagnostic(item, "Break outside supported loop")
                elif isinstance(item, ast.Continue):
                    if loop: edge(ident, loop[1], "continue")
                    else: diagnostic(item, "Continue outside supported loop")
                elif isinstance(item, ast.Raise):
                    diagnostic(item, "Exceptional transfer not modeled; path terminates here")
                elif isinstance(item, (ast.Try, ast.TryStar, ast.With, ast.AsyncWith, ast.AsyncFor, ast.Match)):
                    diagnostic(item, "Opaque construct: internal flow and successors unknown")
                else:
                    edge(ident, current)
                for child in ast.walk(item):
                    if isinstance(child, (ast.ListComp, ast.DictComp, ast.SetComp, ast.GeneratorExp, ast.Yield, ast.YieldFrom, ast.Await, ast.IfExp, ast.BoolOp)):
                        diagnostic(child, "Expression internal control flow is not expanded")
                current = ident
            return current
        if isinstance(fn, ast.AsyncFunctionDef):
            diagnostic(fn, "Async execution is unsupported")
        edge(entry, block(fn.body, exit_))
    discover(ast.parse(source).body)
    if function and not graph["functions"]:
        raise ValueError(f"Function not found: {function}")
    return graph


def combine(graphs):
    result = dict(schema_version="1.0")
    for key in ("sources", "functions", "nodes", "edges", "diagnostics"):
        result[key] = [item for graph in graphs for item in graph[key]]
    result["analysis_id"] = hashlib.sha256("".join(g["analysis_id"] for g in graphs).encode()).hexdigest()
    return result
