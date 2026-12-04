"""Mirror terminal output and human input into a per-run transcript."""
class Tee:
    def __init__(self, terminal, logfile):
        self.terminal = terminal
        self.logfile = logfile

    def write(self, text):
        self.logfile.write(text)
        self.logfile.flush()
        return self.terminal.write(text)

    def flush(self):
        self.logfile.flush()
        self.terminal.flush()

    def __getattr__(self, name):
        return getattr(self.terminal, name)

def read_response(logfile):
    # Explicit prompt printing also works with redirected/piped stdin.
    print("> ", end="", flush=True)
    answer = input("")
    # Terminal input echo does not pass through stdout, so record it separately.
    logfile.write(answer + "\n")
    logfile.flush()
    return answer
