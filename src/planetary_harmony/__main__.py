"""Make python -m planetary_harmony use the same CLI as the installed command."""

from .cli import main

raise SystemExit(main())
