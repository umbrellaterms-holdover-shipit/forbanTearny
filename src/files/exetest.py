from forbantearny.config import resource_path
import ctypes
from ctypes import wintypes
import time
import sys
import shutil
from pathlib import Path
import os
import random

# =====================================================================
# --- Win32 API Constants & Magic Numbers ---
# These hex values are defined in the official Windows C++ headers 
# (like winbase.h and winnt.h). We have to hardcode them here because 
# Python doesn't natively know C++ macro definitions.
# =====================================================================

# 0x00000004: Tells Windows to load the executable into memory, 
# allocate its stack, and set up its environment, but pause the main 
# thread before executing the very first instruction. 
# We need this so the process doesn't do anything before we lock it in the Job Object.
CREATE_SUSPENDED = 0x00000004

# 0x01000000: If the Python script itself is already running inside a Job Object 
# (which happens often in IDEs or Windows Terminal), child processes inherit it. 
# This flag forces the new process to "break away" from Python's job so we can 
# assign it to our own custom sandbox job.
CREATE_BREAKAWAY_FROM_JOB = 0x01000000

# 0x00002000: Instructs the OS that if the handle to our Job Object is closed 
# (either intentionally by us, or if our Python script crashes), Windows must 
# instantly terminate all processes and child processes inside the job.
JOB_OBJECT_LIMIT_KILL_ON_JOB_CLOSE = 0x00002000

# 0x00000100: Tells the OS to actually enforce the 'ProcessMemoryLimit' value 
# we provide later. Without this flag, the memory limit is ignored.
JOB_OBJECT_LIMIT_PROCESS_MEMORY = 0x00000100

# 9: This is the integer value for the 'JobObjectExtendedLimitInformation' enum.
# It tells the SetInformationJobObject API that the data structure we are handing it 
# is specifically a JOBOBJECT_EXTENDED_LIMIT_INFORMATION struct, so it knows how to parse it.
JobObjectExtendedLimitInformation = 9

# 258 (or 0x00000102): The standard Windows return code for "timeout".
# It means the WaitForSingleObject timer ran out before the process finished or crashed.
WAIT_TIMEOUT = 258


# --- Win32 Structures ---
class PROCESS_INFORMATION(ctypes.Structure):
    _fields_ = [
        ('hProcess', wintypes.HANDLE),
        ('hThread', wintypes.HANDLE),
        ('dwProcessId', wintypes.DWORD),
        ('dwThreadId', wintypes.DWORD),
    ]

class STARTUPINFO(ctypes.Structure):
    _fields_ = [
        ('cb', wintypes.DWORD),
        ('lpReserved', wintypes.LPWSTR),
        ('lpDesktop', wintypes.LPWSTR),
        ('lpTitle', wintypes.LPWSTR),
        ('dwX', wintypes.DWORD),
        ('dwY', wintypes.DWORD),
        ('dwXSize', wintypes.DWORD),
        ('dwYSize', wintypes.DWORD),
        ('dwXCountChars', wintypes.DWORD),
        ('dwYCountChars', wintypes.DWORD),
        ('dwFillAttribute', wintypes.DWORD),
        ('dwFlags', wintypes.DWORD),
        ('wShowWindow', wintypes.WORD),
        ('cbReserved2', wintypes.WORD),
        ('lpReserved2', ctypes.c_void_p),
        ('hStdInput', wintypes.HANDLE),
        ('hStdOutput', wintypes.HANDLE),
        ('hStdError', wintypes.HANDLE),
    ]

class JOBOBJECT_BASIC_LIMIT_INFORMATION(ctypes.Structure):
    _fields_ = [
        ('PerProcessUserTimeLimit', wintypes.LARGE_INTEGER),
        ('PerJobUserTimeLimit', wintypes.LARGE_INTEGER),
        ('LimitFlags', wintypes.DWORD),
        ('MinimumWorkingSetSize', ctypes.c_size_t),
        ('MaximumWorkingSetSize', ctypes.c_size_t),
        ('ActiveProcessLimit', wintypes.DWORD),
        ('Affinity', ctypes.c_size_t),
        ('PriorityClass', wintypes.DWORD),
        ('SchedulingClass', wintypes.DWORD),
    ]

class IO_COUNTERS(ctypes.Structure):
    _fields_ = [
        ('ReadOperationCount', ctypes.c_ulonglong),
        ('WriteOperationCount', ctypes.c_ulonglong),
        ('OtherOperationCount', ctypes.c_ulonglong),
        ('ReadTransferCount', ctypes.c_ulonglong),
        ('WriteTransferCount', ctypes.c_ulonglong),
        ('OtherTransferCount', ctypes.c_ulonglong),
    ]

class JOBOBJECT_EXTENDED_LIMIT_INFORMATION(ctypes.Structure):
    _fields_ = [
        ('BasicLimitInformation', JOBOBJECT_BASIC_LIMIT_INFORMATION),
        ('IoInfo', IO_COUNTERS),
        ('ProcessMemoryLimit', ctypes.c_size_t),
        ('JobMemoryLimit', ctypes.c_size_t),
        ('PeakProcessMemoryUsed', ctypes.c_size_t),
        ('PeakJobMemoryUsed', ctypes.c_size_t),
    ]

# --- Core Runner ---
def test_executable(filepath: str) -> tuple[bool, bool]:
    """
    Returns: (did_it_run, running_after_15s)
    """
    kernel32 = ctypes.windll.kernel32

    # 1. Create the Job Object container
    h_job = kernel32.CreateJobObjectW(None, None)
    if not h_job:
        return False, False

    try:
        # Construct the rules for the job object
        limits = JOBOBJECT_EXTENDED_LIMIT_INFORMATION()
        limits.BasicLimitInformation.LimitFlags = (
            JOB_OBJECT_LIMIT_KILL_ON_JOB_CLOSE |
            JOB_OBJECT_LIMIT_PROCESS_MEMORY
        )
        
        # Windows requires memory limits to be provided in raw bytes.
        # 5 * 1024 (KB) * 1024 (MB) * 1024 (GB) = 5,368,709,120 bytes.
        limits.ProcessMemoryLimit = 5 * 1024 * 1024 * 1024 

        # Apply the rules to the job object
        success = kernel32.SetInformationJobObject(
            h_job,
            JobObjectExtendedLimitInformation,
            ctypes.byref(limits),
            ctypes.sizeof(limits)
        )
        if not success:
            return False, False

        # 2. Prepare to spawn the process
        si = STARTUPINFO()
        si.cb = ctypes.sizeof(si)
        pi = PROCESS_INFORMATION()

        created = kernel32.CreateProcessW(
            filepath,
            None,
            None,
            None,
            False,
            CREATE_SUSPENDED | CREATE_BREAKAWAY_FROM_JOB,
            None,
            None,
            ctypes.byref(si),
            ctypes.byref(pi)
        )

        if not created:
            return False, False

        try:
            # 3. Assign Process to Job and Resume
            if not kernel32.AssignProcessToJobObject(h_job, pi.hProcess):
                # Process 1 means arbitrary failure code
                kernel32.TerminateProcess(pi.hProcess, 1)
                return False, False

            # Allow the main thread of the executable to actually begin executing
            kernel32.ResumeThread(pi.hThread)
            did_it_run = True

            # 4. Wait 15 seconds
            # Windows API timers are always in milliseconds. 15 * 1000 = 15000 ms.
            wait_result = kernel32.WaitForSingleObject(pi.hProcess, 5000)
            
            # If the wait timed out, the process is still running. 
            # If it returns anything else (like 0), the process exited or crashed.
            running_after_5s = (wait_result == WAIT_TIMEOUT)

            # Cleanup process (0 is the arbitrary success exit code we assign to the termination)
            kernel32.TerminateProcess(pi.hProcess, 0)
            return did_it_run, running_after_5s

        finally:
            # Clean up the thread and process handles (does not kill the process, just closes the pointers to it)
            kernel32.CloseHandle(pi.hThread)
            kernel32.CloseHandle(pi.hProcess)

    finally:
        # Closing the job handle here triggers JOB_OBJECT_LIMIT_KILL_ON_JOB_CLOSE,
        # which acts as our ultimate safety net to wipe out any remaining processes.
        kernel32.CloseHandle(h_job)


if __name__ == "__main__":
    source_dir = str(resource_path('runtime') / 'genetic_sources')
    good = set()
    while True:
        genetic_sources_path = Path(source_dir)
        exes = [f.absolute() for f in genetic_sources_path.rglob('*.exe') if f.is_file()]

        for target in exes:
            target_exe = str(target).replace('/', '\\')
            if target_exe in good:
                continue
            print("Testing:", target_exe)
            did_run, still_running = test_executable(target_exe)
            if did_run:
                filename = os.path.split(target)[-1]
                destination = os.path.join("C:/Users/Admin/Desktop", filename)
                shutil.copy(target, destination)
                good.add(target_exe)
            else:
                if random.random() > 0.39:
                    target.unlink()
        print("Sleeping...")
        time.sleep(60)

    target = sys.argv[1] if len(sys.argv) > 1 else "arbitrary_blob.exe"
    did_run, still_running = test_executable(target)

    print(f"Did it run:             {did_run}")
    print(f"Running after 15s:      {still_running}")
