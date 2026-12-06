"""Interactive shell. No argparse, subprocess shell, or persistent history."""
import json
import sys

from .registry import CAPABILITIES, describe, invoke, new_instance, reset_instance, close_instance, close_all

GLOBAL = {
    "capabilities": "List available capability groups",
    "use": "use CAPABILITY [INSTANCE] — create or switch to an instance",
    "instances": "List named live instances",
    "switch": "switch INSTANCE — select an existing instance",
    "back": "Return to the root prompt, keeping all instances",
    "reset": "Reset the selected instance",
    "close": "close [INSTANCE] — discard an instance",
    "help": "help [CAPABILITY] — show available commands",
    "exit": "Exit and discard session state",
}


def split_command(line):
    """Whitespace and quotes group text; backslashes remain literal (Windows paths).

    Either quote style works; double a matching quote inside a quoted value to
    include that quote. Adjacent quoted/unquoted pieces form one argument.
    """
    args, token = [], []
    quote, started, i = None, False, 0
    while i < len(line):
        char = line[i]
        if quote:
            if char == quote:
                if i + 1 < len(line) and line[i + 1] == quote:
                    token.append(char)
                    i += 1
                else:
                    quote = None
            else:
                token.append(char)
        elif char in "\"'":
            quote, started = char, True
        elif char.isspace():
            if started:
                args.append("".join(token))
                token, started = [], False
        else:
            token.append(char)
            started = True
        i += 1
    if quote:
        raise ValueError("Unclosed quote")
    if started:
        args.append("".join(token))
    return args


def require(args, minimum, maximum, usage):
    if not minimum <= len(args) <= maximum:
        raise ValueError("Usage: " + usage)


def make_session():
    return {"instances": {}, "current": None, "running": True}


def current_capability(session):
    name = session["current"]
    return session["instances"][name]["capability"] if name else None


def help_text(session, capability=None):
    capability = capability or current_capability(session)
    lines = [f"{name:<14} {desc}" for name, desc in GLOBAL.items()]
    if capability:
        if capability not in CAPABILITIES:
            raise ValueError(f"Unknown capability: {capability}")
        lines.append(f"\n{capability} operations:")
        for name, meta in describe(capability)[capability]["operations"].items():
            usage = " ".join((name, *meta["params"]))
            lines.append(f"{usage:<28} {meta['description']}")
    return "\n".join(lines)


def execute(session, line):
    words = split_command(line)
    if not words:
        return None
    command, *args = words
    instances, current = session["instances"], session["current"]
    if command == "help" or command == "?":
        require(args, 0, 1, "help [CAPABILITY]")
        return help_text(session, args[0] if args else None)
    if command == "capabilities":
        require(args, 0, 0, "capabilities")
        return {k: v["description"] for k, v in CAPABILITIES.items()}
    if command == "instances":
        require(args, 0, 0, "instances")
        return [{"name": k, "capability": v["capability"], "selected": k == current}
                for k, v in instances.items()]
    if command == "use":
        require(args, 1, 2, "use CAPABILITY [INSTANCE]")
        capability, name = args[0], args[-1]
        if name in instances:
            if instances[name]["capability"] != capability:
                raise ValueError("Name is already used by a different capability")
        else:
            new_instance(instances, capability, name)
        session["current"] = name
        return help_text(session)
    if command == "switch":
        require(args, 1, 1, "switch INSTANCE")
        if args[0] not in instances:
            raise ValueError("Unknown instance")
        session["current"] = args[0]
        return f"Selected {args[0]}"
    if command == "back":
        require(args, 0, 0, "back")
        session["current"] = None
        return None
    if command == "reset":
        require(args, 0, 0, "reset")
        if not current:
            raise ValueError("Select an instance first")
        reset_instance(instances, current)
        return f"Reset {current}"
    if command == "close":
        require(args, 0, 1, "close [INSTANCE]")
        name = args[0] if args else current
        if name not in instances:
            raise ValueError("Unknown instance; select or name one first")
        close_instance(instances, name)
        if name == current:
            session["current"] = None
        return f"Closed {name}"
    if command == "exit" or command == "quit":
        require(args, 0, 0, "exit")
        close_all(instances)
        session.update(current=None, running=False)
        return None
    if current is None:
        raise ValueError("Select a capability with use; type help for commands")
    return invoke(instances, current, command, args)


def completions(session, line):
    """Return completion candidates for the first word or capability/instance names."""
    parts = line.split()
    if not parts or (len(parts) == 1 and not line[-1:].isspace()):
        candidates = set(GLOBAL)
        capability = current_capability(session)
        if capability:
            candidates.update(describe(capability)[capability]["operations"])
        prefix = parts[0] if parts else ""
    elif parts[0] in ("use", "help") and len(parts) <= 2:
        candidates = CAPABILITIES
        prefix = "" if line[-1:].isspace() else parts[-1]
    elif parts[0] in ("switch", "close") and len(parts) <= 2:
        candidates = session["instances"]
        prefix = "" if line[-1:].isspace() else parts[-1]
    else:
        return []
    return sorted(value for value in candidates if value.startswith(prefix))


def enable_completion(session):
    try:
        import readline
    except ImportError:
        return
    readline.set_completer_delims(" \t\n")
    def complete(text, index):
        values = completions(session, readline.get_line_buffer()[:readline.get_endidx()])
        return values[index] if index < len(values) else None
    readline.set_completer(complete)
    readline.parse_and_bind("tab: complete")
    # Do not write a history file. Disable history collection if supported,
    # because commands can contain private paths and text.
    if hasattr(readline, "set_auto_history"):
        readline.set_auto_history(False)


def main():
    from time import monotonic
    from .telemetry import Session
    session = make_session()
    telemetry = Session()
    if sys.stdin.isatty():
        enable_completion(session)
    print("forbanTearny Playground | help, capabilities, exit")
    try:
        while session["running"]:
            try:
                line = input(f"{session['current'] or 'forban'} > ")
                cap = current_capability(session)
                began = monotonic()
                op = None
                ok = False
                try:
                    words = split_command(line)
                    op = words[0] if words else None
                    result = execute(session, line)
                    ok = True
                    if result is not None:
                        print(result if isinstance(result, str) else json.dumps(result, indent=2, ensure_ascii=False))
                except Exception as exc:
                    telemetry.failure(cap,op or "parse",exc)
                    raise
                finally:
                    if op is not None:
                        selected = current_capability(session) if ok and op in ("use","switch") else cap
                        telemetry.command(selected,op,ok,round((monotonic()-began)*1000))
            except EOFError:
                execute(session, "exit")
                print()
            except KeyboardInterrupt:
                print("\nInterrupted; session remains open.")
            except Exception as error:
                print(f"Error: {error}")
    finally:
        telemetry.close()
