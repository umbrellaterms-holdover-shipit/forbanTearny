"""Bounded snapshots without invoking repr, properties, or custom iterators."""
import math
import json
from itertools import islice


class Serializer:
    def __init__(self, depth=5, items=30, string=300, budget=15000):
        self.depth, self.items, self.string, self.budget = depth, items, string, budget
        self.identities = {}
        self.retained = []  # Prevent id reuse within the recording.

    def snapshot(self, variables):
        self.remaining = self.budget
        self.seen = set()
        result = self.value(variables, 0)
        if len(json.dumps(result, ensure_ascii=True).encode("utf-8")) > self.budget:
            return {"status": "truncated", "reason": "snapshot_budget"}
        return result

    def value(self, obj, depth):
        self.remaining -= 80
        if self.remaining < 0:
            return {"status": "truncated", "reason": "snapshot_budget"}
        typ = type(obj)
        if obj is None or typ in (bool, int):
            if typ is int and obj.bit_length() > 4096:
                return {"status": "truncated", "reason": "integer_size"}
            return obj
        if typ is float:
            return obj if math.isfinite(obj) else {"type": "float", "value": str(obj)}
        if typ is str:
            limit = min(self.string, max(0, self.remaining // 6))
            text = obj[:limit]
            self.remaining -= len(text) * 6
            return text if len(obj) <= limit else {"type": "str", "value": text, "status": "truncated"}
        key = id(obj)
        if key not in self.identities:
            self.identities[key] = f"o{len(self.identities) + 1}"
            self.retained.append(obj)
        identity = self.identities[key]
        if key in self.seen:
            return {"ref": identity}
        self.seen.add(key)
        result = {"object_id": identity, "type": typ.__name__}
        if depth >= self.depth:
            return dict(result, status="truncated", reason="depth")
        try:
            if typ in (list, tuple, set, frozenset):
                result["items"] = [self.value(v, depth + 1) for v in islice(obj, self.items)]
                if len(obj) > self.items: result["status"] = "truncated"
            elif typ is dict:
                result["entries"] = []
                for i, (k, v) in enumerate(obj.items()):
                    if i >= self.items: break
                    result["entries"].append([self.value(k, depth + 1), self.value(v, depth + 1)])
                if len(obj) > self.items: result["status"] = "truncated"
            else:
                # Bypass overridden __getattribute__; reject descriptors for __dict__.
                descriptor = next((base.__dict__["__dict__"] for base in typ.__mro__ if "__dict__" in base.__dict__), None)
                import types
                if isinstance(descriptor, types.GetSetDescriptorType):
                    fields = object.__getattribute__(obj, "__dict__")
                    result["fields"] = self.value(fields, depth + 1)
                else:
                    result["status"] = "unsupported"
        except Exception as error:
            result.update(status="error", error=type(error).__name__)
        return result


def differences(before, after):
    def entries(snapshot):
        return {k: v for k, v in snapshot.get("entries", []) if type(k) is str}
    old, new = entries(before), entries(after)
    changes = []
    for name in sorted(old.keys() | new.keys()):
        if name not in old: kind = "created"
        elif name not in new: kind = "disappeared"
        elif old[name] == new[name]: continue
        elif isinstance(old[name], dict) and isinstance(new[name], dict) and old[name].get("object_id") == new[name].get("object_id") and "object_id" in old[name]:
            kind = "contents_changed"
        else: kind = "reassigned"
        changes.append(dict(variable=name, kind=kind))
    if incomplete(before) or incomplete(after):
        changes.append(dict(variable=None, kind="unknown", reason="incomplete_snapshot"))
    return changes


def incomplete(value):
    if isinstance(value, dict):
        return "status" in value or any(incomplete(v) for v in value.values())
    if isinstance(value, list): return any(incomplete(v) for v in value)
    return False
