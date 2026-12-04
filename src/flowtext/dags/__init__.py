"""DAG interfaces, execution, and migration support."""

from flowtext.dags.executor import execute_graph
from flowtext.dags.interfaces import DAGInterfaceError, graph_interface

__all__ = ["DAGInterfaceError", "execute_graph", "graph_interface"]

