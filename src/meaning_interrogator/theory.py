from dataclasses import replace

class Theory:
    def __init__(self):
        self.assertions = []
        self._next_id = 1

    def add_many(self, assertions):
        added = []
        for assertion in assertions:
            item = replace(assertion, id=str(self._next_id))
            self._next_id += 1
            self.assertions.append(item)
            added.append(item)
        return added

    def retract(self, assertion_id):
        for item in self.assertions:
            if item.id == str(assertion_id):
                self.assertions.remove(item)
                return item
        raise ValueError(f"No active assertion with ID {assertion_id}")
