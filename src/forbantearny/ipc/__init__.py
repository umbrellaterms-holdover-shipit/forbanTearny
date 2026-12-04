"""Bounded filesystem byte channels; no runtime services or third-party imports."""
from .channel import Block, FileChannel

__all__ = ['Block', 'FileChannel']
