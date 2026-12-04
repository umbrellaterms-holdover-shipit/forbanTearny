from typing import Callable, List, Tuple, Any, Set, Protocol
from dataclasses import dataclass

# =====================================================================
# Core Data Structures & Interfaces
# =====================================================================

@dataclass(frozen=True)
class WME:
    """Working Memory Element: A triple representing a known fact.
    Frozen dataclass provides __hash__ and __eq__ for use in sets."""
    s: str
    p: str
    o: Any

    def __repr__(self):
        return f"({self.s}, {self.p}, {self.o})"

# Define a Protocol so JoinNode doesn't care if it's talking to a BetaMemory or TerminalNode
class TokenReceiver(Protocol):
    def activate(self, token: Tuple[WME, ...]) -> None: ...
    def retract(self, token: Tuple[WME, ...]) -> None: ...

# =====================================================================
# Memory Nodes
# =====================================================================

class AlphaMemory:
    """Stores WMEs and propagates both activations and retractions."""
    def __init__(self):
        self.items: Set[WME] = set()
        self.successors: List['JoinNode'] = []

    def activate(self, wme: WME):
        if wme not in self.items:
            self.items.add(wme)
            for succ in self.successors:
                succ.right_activate(wme)

    def retract(self, wme: WME):
        if wme in self.items:
            self.items.remove(wme)
            for succ in self.successors:
                succ.right_retract(wme)


class BetaMemory:
    """Stores partial tokens and handles downstream retraction cascading."""
    def __init__(self):
        self.items: Set[Tuple[WME, ...]] = set()
        self.successors: List['JoinNode'] = []

    def activate(self, token: Tuple[WME, ...]):
        if token not in self.items:
            self.items.add(token)
            for succ in self.successors:
                succ.left_activate(token)

    def retract(self, token: Tuple[WME, ...]):
        if token in self.items:
            self.items.remove(token)
            for succ in self.successors:
                succ.left_retract(token)


# =====================================================================
# Network Nodes
# =====================================================================

class AlphaNode:
    def __init__(self, test_func: Callable[[WME], bool], amem: AlphaMemory):
        self.test_func = test_func
        self.amem = amem

    def activate(self, wme: WME):
        if self.test_func(wme):
            self.amem.activate(wme)

    def retract(self, wme: WME):
        if self.test_func(wme):
            self.amem.retract(wme)


class JoinNode:
    def __init__(self, bmem_left: BetaMemory, amem_right: AlphaMemory, 
                    join_test: Callable[[Tuple[WME, ...], WME], bool], bmem_out: TokenReceiver):
        self.bmem_left = bmem_left
        self.amem_right = amem_right
        self.join_test = join_test
        self.bmem_out = bmem_out
        
        if self.bmem_left:
            self.bmem_left.successors.append(self)
        self.amem_right.successors.append(self)

    def left_activate(self, token: Tuple[WME, ...]):
        for wme in self.amem_right.items:
            if self.join_test(token, wme):
                self.bmem_out.activate(token + (wme,))

    def right_activate(self, wme: WME):
        for token in self.bmem_left.items:
            if self.join_test(token, wme):
                self.bmem_out.activate(token + (wme,))

    def left_retract(self, token: Tuple[WME, ...]):
        """Symmetric to left_activate: re-evaluates and pushes retractions down."""
        for wme in self.amem_right.items:
            if self.join_test(token, wme):
                self.bmem_out.retract(token + (wme,))

    def right_retract(self, wme: WME):
        """Symmetric to right_activate: re-evaluates and pushes retractions down."""
        for token in self.bmem_left.items:
            if self.join_test(token, wme):
                self.bmem_out.retract(token + (wme,))


class TerminalNode:
    """Executes actions for activations and cleanups for retractions."""
    def __init__(self, action_func: Callable[[Tuple[WME, ...]], None], 
                    retract_func: Callable[[Tuple[WME, ...]], None] = None):
        self.action_func = action_func
        self.retract_func = retract_func

    def activate(self, token: Tuple[WME, ...]):
        self.action_func(token)

    def retract(self, token: Tuple[WME, ...]):
        if self.retract_func:
            self.retract_func(token)


class ReteNetwork:
    def __init__(self):
        self.alpha_nodes: List[AlphaNode] = []

    def add_alpha_node(self, test_func: Callable[[WME], bool], amem: AlphaMemory) -> AlphaNode:
        node = AlphaNode(test_func, amem)
        self.alpha_nodes.append(node)
        return node

    def assert_fact(self, wme: WME):
        for node in self.alpha_nodes:
            node.activate(wme)

    def retract_fact(self, wme: WME):
        """Removes a fact from the root of the network."""
        for node in self.alpha_nodes:
            node.retract(wme)


# =====================================================================
# Execution Pipeline
# =====================================================================

def on_assert(token: Tuple[WME, ...]):
    print(f"RULE FIRED (Asserted): {token[0].s} is the grandparent of {token[1].o}")

def on_retract(token: Tuple[WME, ...]):
    print(f"RULE FIRED (Retracted): {token[0].s} is NO LONGER the grandparent of {token[1].o}")


def main():
    # Setup network topologies
    net = ReteNetwork()
    parent_amem = AlphaMemory()
    net.add_alpha_node(lambda wme: wme.p == "parent_of", parent_amem)

    dummy_bmem = BetaMemory()
    dummy_bmem.items.add(()) 

    bmem_first_parent = BetaMemory()
    join1 = JoinNode(dummy_bmem, parent_amem, lambda t, w: True, bmem_first_parent)

    terminal = TerminalNode(action_func=on_assert, retract_func=on_retract)

    join2 = JoinNode(
        bmem_left=bmem_first_parent,
        amem_right=parent_amem,
        join_test=lambda token, wme_new: token[0].o == wme_new.s,
        bmem_out=terminal
    )

    # Execution Pipeline
    wme1 = WME("Abe", "parent_of", "Homer")
    wme2 = WME("Homer", "parent_of", "Bart")

    print("--- Step 1: Asserting Facts ---")
    net.assert_fact(wme1)
    net.assert_fact(wme2)

    print("\n--- Current State Verification ---")
    print(f"Alpha Memory items: {parent_amem.items}")
    print(f"Beta Memory (First Parent) items: {bmem_first_parent.items}")

    print("\n--- Step 2: Retracting Fact (Homer parent_of Bart) ---")
    net.retract_fact(wme2)

    print("\n--- Post-Retraction State Verification ---")
    print(f"Alpha Memory items: {parent_amem.items}")
    print(f"Beta Memory (First Parent) items: {bmem_first_parent.items}")


if __name__ == "__main__":
    main()