import os
import pathlib


def cwd_as_path() -> pathlib.Path:
    return pathlib.Path(os.getcwd())

def check_then_iterate(check_function, iterate_function, max_attempts: int = 10):
    """Check a condition and iterate if not met, up to a maximum number of attempts."""
    attempts = 0
    while not check_function() and attempts < max_attempts:
        iterate_function()
        attempts += 1

def change_directory_to_project_root(root_path_definition="pyproject.toml", max_attempts: int = 10) -> pathlib.Path:
    """Get the root directory of the project."""

    check_function = lambda: os.path.exists(root_path_definition)
    iterate_function = lambda: os.chdir("..")

    check_then_iterate(check_function, iterate_function, max_attempts)
    return cwd_as_path()