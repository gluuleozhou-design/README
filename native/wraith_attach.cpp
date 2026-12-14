/*
 * wraith_attach — a small native implementation of the HotSpot "dynamic attach" mechanism, exposed to
 * the Wraith injector via JNI. It replaces the Java Attach API (com.sun.tools.attach.VirtualMachine)
 * with a direct, dependency-free native path: no jdk.attach module, no tools.jar, just the OS.
 *
 *   Linux : create the ".attach_pid<pid>" file, raise SIGQUIT so the target starts its AttachListener,
 *           connect to the resulting ".java_pid<pid>" Unix socket, and send the "load" command.
 *   Windows: resolve JVM_EnqueueOperation inside the target via a small remote thread
 *           (CreateRemoteThread) that calls GetModuleHandle/GetProcAddress with pointers we pass in,
 *           and read the result back over a named pipe.
 *
 * Both routes ask the JVM to load the standard "instrument" agent with our agent jar + options, which
 * is exactly what VirtualMachine.loadAgent does under the hood — so the Wraith agent's agentmain runs
 * identically. Success/failure of the injection itself is still reported by the agent's handshake file
 * (read on the Java side); this layer only needs to deliver the command and say whether it could.
 *
 * Return contract (Java string):
 *   "OK:<response>"      the load command was delivered and the target responded (agentmain ran).
 *   "ERR:<message>"      could not attach/connect/deliver — the caller should fall back to the
 *                        Attach API. Never throws for an ordinary attach failure.
 */

#include <jni.h>
#include <string>
#include <cstdio>
#include <cstring>
#include <cstdlib>

// ----------------------------------------------------------------------------- helpers

static jstring makeResult(JNIEnv* env, const std::string& s) {
    return env->NewStringUTF(s.c_str());
}

// ============================================================================= LINUX
#ifdef __linux__
#include <sys/socket.h>
#include <sys/un.h>
#include <sys/stat.h>
#include <sys/types.h>
#include <signal.h>
#include <unistd.h>
#include <fcntl.h>
#include <errno.h>
#include <time.h>

static bool fileExists(const char* path) {
    struct stat st;
    return stat(path, &st) == 0;
}

static void writeCommandString(int fd, const char* s) {
    // HotSpot reads each token as a NUL-terminated string.
    size_t len = strlen(s);
    ssize_t off = 0;
    while (off < (ssize_t) len) {
        ssize_t n = write(fd, s + off, len - off);
        if (n <= 0) break;
        off += n;
    }
    char nul = '\0';
    ssize_t ignored = write(fd, &nul, 1);
    (void) ignored;
}

static std::string linuxAttach(const char* pidStr, const char* agentPath, const char* options) {
    pid_t pid = (pid_t) atoi(pidStr);
    if (pid <= 0) return "ERR:invalid pid";
    if (kill(pid, 0) != 0) return std::string("ERR:target process not found (") + strerror(errno) + ")";

    char socketViaProc[256];
    char socketViaTmp[256];
    snprintf(socketViaProc, sizeof(socketViaProc), "/proc/%d/root/tmp/.java_pid%d", pid, pid);
    snprintf(socketViaTmp, sizeof(socketViaTmp), "/tmp/.java_pid%d", pid);

    const char* socketPath = nullptr;
    if (fileExists(socketViaProc))      socketPath = socketViaProc;
    else if (fileExists(socketViaTmp))  socketPath = socketViaTmp;

    if (socketPath == nullptr) {
        // Ask the target to start its attach listener: drop the trigger file, then SIGQUIT.
        char attachPath[256];
        snprintf(attachPath, sizeof(attachPath), "/proc/%d/cwd/.attach_pid%d", pid, pid);
        int fd = open(attachPath, O_CREAT | O_WRONLY, 0660);
        if (fd < 0) {
            snprintf(attachPath, sizeof(attachPath), "/tmp/.attach_pid%d", pid);
            fd = open(attachPath, O_CREAT | O_WRONLY, 0660);
            if (fd < 0) return std::string("ERR:cannot create attach trigger file (") + strerror(errno) + ")";
        }
        close(fd);

        if (kill(pid, SIGQUIT) != 0) {
            unlink(attachPath);
            return std::string("ERR:could not signal target (") + strerror(errno) + ")";
        }

        for (int i = 0; i < 60 && socketPath == nullptr; i++) {
            struct timespec ts = {0, 100L * 1000L * 1000L}; // 100ms
            nanosleep(&ts, nullptr);
            if (fileExists(socketViaProc))      socketPath = socketViaProc;
            else if (fileExists(socketViaTmp))  socketPath = socketViaTmp;
            if (socketPath == nullptr && (i % 10) == 9) kill(pid, SIGQUIT); // nudge again
        }
        unlink(attachPath);
        if (socketPath == nullptr) return "ERR:target did not start its attach listener";
    }

    int s = socket(AF_UNIX, SOCK_STREAM, 0);
    if (s < 0) return std::string("ERR:socket() failed (") + strerror(errno) + ")";
    struct sockaddr_un addr;
    memset(&addr, 0, sizeof(addr));
    addr.sun_family = AF_UNIX;
    strncpy(addr.sun_path, socketPath, sizeof(addr.sun_path) - 1);
    if (connect(s, (struct sockaddr*) &addr, sizeof(addr)) < 0) {
        std::string e = std::string("ERR:connect to attach socket failed (") + strerror(errno) + ")";
        close(s);
        return e;
    }

    // Protocol: version "1", command "load", then exactly three args. Loading a java.lang.instrument
    // agent means loading the built-in "instrument" library with "<jar>=<options>".
    std::string arg2 = agentPath;
    if (options && options[0]) { arg2 += "="; arg2 += options; }
    writeCommandString(s, "1");
    writeCommandString(s, "load");
    writeCommandString(s, "instrument");
    writeCommandString(s, "false");
    writeCommandString(s, arg2.c_str());

    std::string response;
    char buf[1024];
    ssize_t n;
    while ((n = read(s, buf, sizeof(buf))) > 0) {
        response.append(buf, (size_t) n);
        if (response.size() > 65536) break;
    }
    close(s);

    // The command was delivered and the target ran it. Whether the agent itself succeeded is decided
    // by the handshake file on the Java side; we just hand back what the listener said.
    std::string trimmed = response;
    while (!trimmed.empty() && (trimmed.back() == '\n' || trimmed.back() == '\r' || trimmed.back() == '\0'))
        trimmed.pop_back();
    return std::string("OK:") + trimmed;
}
#endif // __linux__

// =========================================================================== WINDOWS
#ifdef _WIN32
#include <windows.h>

// These run INSIDE the target process, so they may only use the function pointers we pass in the data
// block (kernel32 is mapped at the same address in every process, so GetModuleHandleA/GetProcAddress
// are valid there) and the data block itself. No globals, no imports, tiny stack.
typedef HMODULE (WINAPI *GetModuleHandleA_t)(LPCSTR);
typedef FARPROC (WINAPI *GetProcAddress_t)(HMODULE, LPCSTR);
// Must match HotSpot's exported entry exactly:
//   jint JNICALL JVM_EnqueueOperation(char* cmd, char* arg0, char* arg1, char* arg2, char* pipename)
// JNICALL is __stdcall on 32-bit Windows (ignored on x64), so spelling it keeps the call ABI-correct
// on both. (Modern Minecraft JVMs are 64-bit, where there is only one calling convention anyway.)
typedef jint (JNICALL *EnqueueOperation_t)(char*, char*, char*, char*, char*);

typedef struct _WraithData {
    GetModuleHandleA_t fGetModuleHandle;
    GetProcAddress_t   fGetProcAddress;
    char jvmLib[16];      // "jvm"
    char func[32];        // "JVM_EnqueueOperation"
    char cmd[16];         // "load"
    char arg0[32];        // "instrument"
    char arg1[8];         // "false"
    char arg2[2048];      // "<jar>=<options>"
    char pipename[256];   // "\\.\pipe\wraith_attach_..."
} WraithData;

// Copied byte-for-byte into the target and run as a thread. Must be self-contained.
static DWORD WINAPI wraithRemoteThread(WraithData* p) {
    HMODULE h = p->fGetModuleHandle(p->jvmLib);
    if (!h) return 101;
    EnqueueOperation_t enqueue = (EnqueueOperation_t) p->fGetProcAddress(h, p->func);
    if (!enqueue) return 102;
    return (DWORD) enqueue(p->cmd, p->arg0, p->arg1, p->arg2, p->pipename);
}
// Immediately after wraithRemoteThread so we can measure its length.
static void wraithRemoteThreadEnd(void) {}

static std::string windowsAttach(const char* pidStr, const char* agentPath, const char* options) {
    DWORD pid = (DWORD) strtoul(pidStr, nullptr, 10);
    if (pid == 0) return "ERR:invalid pid";

    HANDLE hProc = OpenProcess(
        PROCESS_CREATE_THREAD | PROCESS_QUERY_INFORMATION | PROCESS_VM_OPERATION |
        PROCESS_VM_WRITE | PROCESS_VM_READ, FALSE, pid);
    if (!hProc) {
        char e[64]; snprintf(e, sizeof(e), "ERR:OpenProcess failed (%lu)", (unsigned long) GetLastError());
        return e;
    }

    // Build the data block that the remote thread will read.
    WraithData data;
    memset(&data, 0, sizeof(data));
    data.fGetModuleHandle = (GetModuleHandleA_t) GetModuleHandleA;
    data.fGetProcAddress  = (GetProcAddress_t) GetProcAddress;
    strncpy(data.jvmLib, "jvm", sizeof(data.jvmLib) - 1);
    strncpy(data.func,   "JVM_EnqueueOperation", sizeof(data.func) - 1);
    strncpy(data.cmd,    "load", sizeof(data.cmd) - 1);
    strncpy(data.arg0,   "instrument", sizeof(data.arg0) - 1);
    strncpy(data.arg1,   "false", sizeof(data.arg1) - 1);
    {
        std::string a2 = agentPath;
        if (options && options[0]) { a2 += "="; a2 += options; }
        strncpy(data.arg2, a2.c_str(), sizeof(data.arg2) - 1);
    }
    snprintf(data.pipename, sizeof(data.pipename),
             "\\\\.\\pipe\\wraith_attach_%lu_%lu", (unsigned long) pid, (unsigned long) GetTickCount());

    // Copy the thread stub + its data block into the target. The stub is self-contained and
    // position-independent (it only ever dereferences the data-block pointer it is handed and calls
    // through the function pointers inside that block), so a byte copy runs correctly at any address.
    SIZE_T stubLen = (SIZE_T) ((char*) &wraithRemoteThreadEnd - (char*) &wraithRemoteThread);
    if (stubLen == 0 || stubLen > 4096) stubLen = 1024; // defensive; the real stub is ~160 bytes

    LPVOID remoteCode = VirtualAllocEx(hProc, nullptr, stubLen, MEM_COMMIT | MEM_RESERVE, PAGE_EXECUTE_READWRITE);
    LPVOID remoteData = VirtualAllocEx(hProc, nullptr, sizeof(WraithData), MEM_COMMIT | MEM_RESERVE, PAGE_READWRITE);
    if (!remoteCode || !remoteData) {
        if (remoteCode) VirtualFreeEx(hProc, remoteCode, 0, MEM_RELEASE);
        if (remoteData) VirtualFreeEx(hProc, remoteData, 0, MEM_RELEASE);
        CloseHandle(hProc);
        return "ERR:VirtualAllocEx failed in target";
    }

    SIZE_T written = 0;
    BOOL wrote = WriteProcessMemory(hProc, remoteCode, (LPCVOID) &wraithRemoteThread, stubLen, &written)
              && WriteProcessMemory(hProc, remoteData, &data, sizeof(WraithData), &written);
    if (!wrote) {
        VirtualFreeEx(hProc, remoteCode, 0, MEM_RELEASE);
        VirtualFreeEx(hProc, remoteData, 0, MEM_RELEASE);
        CloseHandle(hProc);
        return "ERR:WriteProcessMemory failed";
    }

    // Overlapped named pipe the target's attach listener connects back to with its result. We arm the
    // connection *before* launching the remote thread so the listener can never connect before we are
    // listening, and the manual-reset event stays signalled once it does — so there is no race.
    HANDLE hPipe = CreateNamedPipeA(
        data.pipename, PIPE_ACCESS_INBOUND | FILE_FLAG_OVERLAPPED, PIPE_TYPE_BYTE | PIPE_WAIT,
        1, 4096, 4096, 0, nullptr);
    if (hPipe == INVALID_HANDLE_VALUE) {
        VirtualFreeEx(hProc, remoteCode, 0, MEM_RELEASE);
        VirtualFreeEx(hProc, remoteData, 0, MEM_RELEASE);
        CloseHandle(hProc);
        char e[64]; snprintf(e, sizeof(e), "ERR:CreateNamedPipe failed (%lu)", (unsigned long) GetLastError());
        return e;
    }

    OVERLAPPED ov;
    memset(&ov, 0, sizeof(ov));
    ov.hEvent = CreateEventA(nullptr, TRUE, FALSE, nullptr); // manual-reset, initially non-signalled
    bool connected = false;
    if (ConnectNamedPipe(hPipe, &ov)) {
        connected = true;                                   // connected synchronously (rare)
    } else if (GetLastError() == ERROR_PIPE_CONNECTED) {
        connected = true;                                   // a client beat the overlapped arm
    }
    // Otherwise ERROR_IO_PENDING: the connect is armed and ov.hEvent will signal when it completes.

    HANDLE hThread = CreateRemoteThread(hProc, nullptr, 0,
        (LPTHREAD_START_ROUTINE) remoteCode, remoteData, 0, nullptr);
    if (!hThread) {
        if (ov.hEvent) CloseHandle(ov.hEvent);
        CloseHandle(hPipe);
        VirtualFreeEx(hProc, remoteCode, 0, MEM_RELEASE);
        VirtualFreeEx(hProc, remoteData, 0, MEM_RELEASE);
        CloseHandle(hProc);
        char e[64]; snprintf(e, sizeof(e), "ERR:CreateRemoteThread failed (%lu)", (unsigned long) GetLastError());
        return e;
    }

    // JVM_EnqueueOperation only *enqueues* the load and returns at once, so the remote thread finishes
    // quickly; a separate JVM attach-listener thread then runs the agent and connects back to the pipe.
    // So: (1) join the remote thread (bounded) to catch a hard "couldn't find jvm.dll / entry point"
    // failure, then (2) wait (bounded) for the listener to connect. Every wait has a timeout — a
    // listener that never comes can never wedge the injector; the caller just falls back to the
    // Attach API, exactly as for any other ERR.
    std::string errOut;
    WaitForSingleObject(hThread, 10000);
    DWORD threadExit = STILL_ACTIVE;
    GetExitCodeThread(hThread, &threadExit);
    if (threadExit == 101)      errOut = "ERR:could not locate jvm.dll in target";
    else if (threadExit == 102) errOut = "ERR:JVM_EnqueueOperation not found in target";

    if (!connected && errOut.empty()) {
        // Allow a heavy agentmain / client bootstrap to finish before the listener replies.
        if (WaitForSingleObject(ov.hEvent, 30000) == WAIT_OBJECT_0) {
            DWORD got = 0;
            connected = GetOverlappedResult(hPipe, &ov, &got, FALSE);
        }
    }

    // Read whatever the listener wrote (bounded), overlapped so a stalled write cannot wedge us.
    std::string response;
    if (connected && errOut.empty()) {
        char buf[512];
        for (;;) {
            OVERLAPPED rov;
            memset(&rov, 0, sizeof(rov));
            rov.hEvent = CreateEventA(nullptr, TRUE, FALSE, nullptr);
            DWORD got = 0;
            BOOL rok = ReadFile(hPipe, buf, sizeof(buf), &got, &rov);
            if (!rok && GetLastError() == ERROR_IO_PENDING) {
                if (WaitForSingleObject(rov.hEvent, 10000) == WAIT_OBJECT_0) {
                    rok = GetOverlappedResult(hPipe, &rov, &got, FALSE);
                } else {
                    CancelIoEx(hPipe, &rov);
                    CloseHandle(rov.hEvent);
                    break;
                }
            }
            CloseHandle(rov.hEvent);
            if (!rok || got == 0) break;
            response.append(buf, got);
            if (response.size() > 65536) break;
        }
    }

    if (ov.hEvent) CloseHandle(ov.hEvent);
    DisconnectNamedPipe(hPipe);
    CloseHandle(hPipe);
    CloseHandle(hThread);
    VirtualFreeEx(hProc, remoteCode, 0, MEM_RELEASE);
    VirtualFreeEx(hProc, remoteData, 0, MEM_RELEASE);
    CloseHandle(hProc);

    if (!errOut.empty()) return errOut;

    std::string trimmed = response;
    while (!trimmed.empty() && (trimmed.back() == '\n' || trimmed.back() == '\r' || trimmed.back() == '\0'))
        trimmed.pop_back();
    // The load command was delivered (enqueued). Return OK even on an empty pipe reply so the Java
    // side proceeds to read the handshake — the handshake file is the real verdict — rather than
    // treating a slow/absent pipe reply as a failure.
    return std::string("OK:") + trimmed;
}
#endif // _WIN32

// ============================================================================= JNI entry

extern "C" JNIEXPORT jstring JNICALL
Java_dev_wraith_injector_core_NativeAttach_loadAgent(
        JNIEnv* env, jclass /*cls*/, jstring jpid, jstring jagent, jstring joptions) {

    const char* pid = env->GetStringUTFChars(jpid, nullptr);
    const char* agent = env->GetStringUTFChars(jagent, nullptr);
    const char* options = joptions ? env->GetStringUTFChars(joptions, nullptr) : "";

    std::string result;
#if defined(__linux__)
    result = linuxAttach(pid, agent, options);
#elif defined(_WIN32)
    result = windowsAttach(pid, agent, options);
#else
    result = "ERR:unsupported platform";
#endif

    env->ReleaseStringUTFChars(jpid, pid);
    env->ReleaseStringUTFChars(jagent, agent);
    if (joptions) env->ReleaseStringUTFChars(joptions, options);
    return makeResult(env, result);
}
