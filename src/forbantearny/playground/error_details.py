"""Public-safe diagnostic metadata; never serialize exception text or locals."""
TYPES = frozenset(["ValueError","TypeError","KeyError","IndexError","AttributeError","NameError","ImportError","ModuleNotFoundError","FileNotFoundError","FileExistsError","PermissionError","OSError","IOError","RuntimeError","TimeoutError","ConnectionError","EOFError","UnicodeDecodeError","UnicodeEncodeError","JSONDecodeError","OverflowError","ZeroDivisionError","AssertionError","MemoryError","NotImplementedError","PortAudioError","OperationalError","IntegrityError","DatabaseError","ProgrammingError","KeyboardInterrupt","CancelledError","BudgetBlocked","OpenRouterError","SyntaxError","CalledProcessError"])
MODULES = frozenset(["forbantearny.playground.worker","forbantearny.playground.registry","forbantearny.playground.shell","forbantearny.playground.audio_adapter","forbantearny.playground.signal_adapter","forbantearny.playground.tone_adapter","forbantearny.playground.mic_adapter","forbantearny.playground.corpus_adapter","forbantearny.playground.keflex_adapter","forbantearny.playground.genetics_adapter","forbantearny.playground.randomness_adapter","forbantearny.audio.pcm","forbantearny.audio.effects","forbantearny.audio.devices","forbantearny.audio.tones","forbantearny.audio.analysis","forbantearny.audio.composition","forbantearny.text_repository","forbantearny.config","forbantearny.resources","forbantearny.ipc.channel","forbantearny.language.search","forbantearny.language.corpus","forbantearny.language.nlp","forbantearny.language.words","forbantearny.speech.local","waves.chaos.keflex","waves.chaos.gametes","forbantearny.ant_colony","forbantearny.ant_tools","forbantearny.worker_ants","forbantearny.playground.ant_adapter","forbantearny.llm.openrouter"])


def diagnostic(exc):
    frames = []
    tb = exc.__traceback__
    while tb is not None:
        module = tb.tb_frame.f_globals.get("__name__")
        if module in MODULES and 1 <= tb.tb_lineno <= 1000000:
            frames.append({"source": module, "line": tb.tb_lineno})
        tb = tb.tb_next
    kind = type(exc).__name__
    return {"language":"python", "type":kind if kind in TYPES else "other-error",
            "frames":frames[-8:]}
