// SPDX-License-Identifier: GPL-3.0-or-later
#include <jni.h>

#include <arpa/inet.h>
#include <netinet/in.h>
#include <sys/socket.h>
#include <unistd.h>
#include <android/log.h>

#include <atomic>
#include <condition_variable>
#include <chrono>
#include <cstring>
#include <mutex>
#include <string>
#include <thread>
#include <vector>

#include <dsd-neo/app_control/frontend_runtime.h>
#include <dsd-neo/app_control/notification_status.h>
#include <dsd-neo/core/opts.h>
#include <dsd-neo/core/state.h>
#include <dsd-neo/engine/engine.h>
#include <dsd-neo/runtime/bootstrap.h>
#include <dsd-neo/runtime/exitflag.h>
#include <dsd-neo/runtime/shutdown.h>

#include "session_objects.h"

namespace {

constexpr int kOk = 0;
constexpr int kError = -1;
constexpr int kBusy = -2;
constexpr int kSampleRate = 48000;

std::mutex g_lifecycleLock;
std::mutex g_controlLock;
std::mutex g_sendLock;
std::condition_variable g_readyCv;
dsd_android::SessionObjects g_session;
std::thread g_engineThread;
std::atomic<bool> g_running{false};
std::atomic<bool> g_ready{false};
int g_sendFd = -1;
std::string g_lastError;
enum class ModeKind : int { None = 0, Dmr = 1, Nxdn = 2, P25 = 3, M17 = 4, Dpmr = 5 };
std::atomic<int> g_modeKind{static_cast<int>(ModeKind::None)};

int lifecycleStart(dsd_opts*, dsd_state*, void*) {
    {
        std::lock_guard<std::mutex> lock(g_lifecycleLock);
        g_ready.store(true);
    }
    g_readyCv.notify_all();
    return 0;
}

void engineLoop() {
    dsd_opts* opts = g_session.opts();
    dsd_state* state = g_session.state();
    dsd_app_frontend_runtime_start(opts, state);

    dsd_engine_lifecycle_hooks hooks{};
    hooks.start = lifecycleStart;
    const int rc = dsd_engine_run_with_lifecycle(opts, state, &hooks);

    dsd_app_frontend_runtime_stop();
    {
        std::lock_guard<std::mutex> lock(g_lifecycleLock);
        g_ready.store(false);
        g_running.store(false);
        if (rc != 0 && g_lastError.empty()) g_lastError = "DSD-neo engine stopped with code " + std::to_string(rc);
    }
    g_readyCv.notify_all();
}

bool modeFlag(const std::string& mode, std::string* flag) {
    if (mode == "DMR") *flag = "-fs";
    else if (mode == "YSF") *flag = "-fy";
    else if (mode == "P25") *flag = "-f1";
    else if (mode == "P25P2") *flag = "-f2";
    else if (mode == "NXDN48") *flag = "-fi";
    else if (mode == "NXDN96") *flag = "-fn";
    else if (mode == "DPMR") *flag = "-fm";
    else if (mode == "M17") *flag = "-fz";
    else return false;
    return true;
}

std::string jstringUtf8(JNIEnv* env, jstring value) {
    if (value == nullptr) return {};
    const char* chars = env->GetStringUTFChars(value, nullptr);
    if (chars == nullptr) return {};
    std::string text(chars);
    env->ReleaseStringUTFChars(value, chars);
    return text;
}

void closeSenderLocked() {
    if (g_sendFd >= 0) {
        close(g_sendFd);
        g_sendFd = -1;
    }
}

bool stopEngine() {
    dsd_request_shutdown(g_session.opts(), g_session.state());
    {
        std::unique_lock<std::mutex> lifecycle(g_lifecycleLock);
        g_readyCv.wait_for(lifecycle, std::chrono::seconds(5), [] { return !g_running.load(); });
    }
    bool stopped = true;
    if (g_engineThread.joinable()) {
        if (g_engineThread.get_id() == std::this_thread::get_id() || g_running.load()) {
            stopped = false;
        } else {
            g_engineThread.join();
        }
    }
    {
        std::lock_guard<std::mutex> lock(g_sendLock);
        closeSenderLocked();
    }
    return stopped;
}

} // namespace

extern "C" JNIEXPORT jint JNICALL
Java_uk_hamdigital_engine_DigitalVoiceNative_nativeStart(JNIEnv* env, jclass, jstring modeValue, jint inputPort) {
    if (modeValue == nullptr || inputPort < 1024 || inputPort > 65535) return kError;

    std::lock_guard<std::mutex> control(g_controlLock);
    if (g_engineThread.joinable() && !g_running.load()) {
        if (g_engineThread.get_id() != std::this_thread::get_id()) g_engineThread.join();
        else g_engineThread.detach();
    }
    std::unique_lock<std::mutex> lifecycle(g_lifecycleLock);
    if (g_running.load() || g_engineThread.joinable()) return kBusy;

    const std::string mode = jstringUtf8(env, modeValue);
    std::string flag;
    if (!modeFlag(mode, &flag)) {
        g_lastError = "Unsupported digital voice mode: " + mode;
        return kError;
    }

    if (!g_session.exists() && !g_session.create()) {
        g_lastError = "Unable to allocate DSD-neo session state";
        return kError;
    }
    if (!g_session.prepare_for_configure()) {
        g_lastError = "Unable to reset DSD-neo session state";
        return kError;
    }

    dsd_exitflag_store(0);
    g_lastError.clear();
    g_modeKind.store(mode == "DMR" ? static_cast<int>(ModeKind::Dmr)
                     : mode.rfind("NXDN", 0) == 0 ? static_cast<int>(ModeKind::Nxdn)
                     : mode.rfind("P25", 0) == 0 ? static_cast<int>(ModeKind::P25)
                     : mode == "M17" ? static_cast<int>(ModeKind::M17)
                     : mode == "DPMR" ? static_cast<int>(ModeKind::Dpmr)
                     : static_cast<int>(ModeKind::None), std::memory_order_relaxed);
    g_ready.store(false);
    g_running.store(true);

    const std::string input = "udp:127.0.0.1:" + std::to_string(inputPort);
    std::vector<std::string> storage = {
        "dsd-neo", "-i", input, "-s", std::to_string(kSampleRate), "-o", "aaudio",
        "--frontend", "none", flag
    };
    std::vector<char*> argv;
    argv.reserve(storage.size() + 1);
    for (std::string& item : storage) argv.push_back(item.data());
    argv.push_back(nullptr);

    int exitCode = 0;
    const int rc = dsd_runtime_bootstrap(static_cast<int>(storage.size()), argv.data(), g_session.opts(),
                                         g_session.state(), nullptr, &exitCode);
    if (rc != DSD_BOOTSTRAP_CONTINUE) {
        g_session.release_outputs();
        g_running.store(false);
        g_lastError = "DSD-neo rejected configuration (rc=" + std::to_string(rc) +
                      ", exit=" + std::to_string(exitCode) + ")";
        return kError;
    }

    {
        std::lock_guard<std::mutex> sendLock(g_sendLock);
        closeSenderLocked();
        g_sendFd = socket(AF_INET, SOCK_DGRAM, 0);
        if (g_sendFd >= 0) {
            sockaddr_in destination{};
            destination.sin_family = AF_INET;
            destination.sin_port = htons(static_cast<uint16_t>(inputPort));
            destination.sin_addr.s_addr = htonl(INADDR_LOOPBACK);
            if (connect(g_sendFd, reinterpret_cast<sockaddr*>(&destination), sizeof(destination)) != 0) {
                closeSenderLocked();
            }
        }
        if (g_sendFd < 0) {
            g_running.store(false);
            g_session.release_outputs();
            g_lastError = "Unable to create the local PCM transport";
            return kError;
        }
    }

    __android_log_print(ANDROID_LOG_INFO, "Arch705DvNative", "start mode=%s port=%d sampleRate=%d", mode.c_str(), inputPort, kSampleRate);
    g_engineThread = std::thread(engineLoop);
    const bool started = g_readyCv.wait_for(lifecycle, std::chrono::seconds(6),
                                            [] { return g_ready.load() || !g_running.load(); });
    if (!started || !g_ready.load()) {
        g_lastError = g_lastError.empty() ? "DSD-neo did not reach the decode loop" : g_lastError;
        lifecycle.unlock();
        stopEngine();
        return kError;
    }
    __android_log_print(ANDROID_LOG_INFO, "Arch705DvNative", "ready mode=%s port=%d", mode.c_str(), inputPort);
    return kOk;
}

extern "C" JNIEXPORT jint JNICALL
Java_uk_hamdigital_engine_DigitalVoiceNative_nativePushPcm(JNIEnv* env, jclass, jbyteArray data, jint length) {
    if (data == nullptr || length <= 1 || !g_running.load() || !g_ready.load()) return 0;
    jsize available = env->GetArrayLength(data);
    if (length > available) length = available;
    length &= ~1;
    if (length <= 0) return 0;

    jbyte* bytes = env->GetByteArrayElements(data, nullptr);
    if (bytes == nullptr) return kError;
    int sent = -1;
    {
        std::lock_guard<std::mutex> lock(g_sendLock);
        if (g_sendFd >= 0) {
            sent = static_cast<int>(send(g_sendFd, bytes, static_cast<size_t>(length), MSG_DONTWAIT));
        }
    }
    env->ReleaseByteArrayElements(data, bytes, JNI_ABORT);
    return sent;
}

extern "C" JNIEXPORT jstring JNICALL
Java_uk_hamdigital_engine_DigitalVoiceNative_nativeStatus(JNIEnv* env, jclass) {
    char record[DSD_APP_NOTIFICATION_RECORD_SIZE];
    const size_t written = dsd_app_notification_encode(record, sizeof(record));
    if (written == 0) return nullptr;
    return env->NewStringUTF(record);
}

extern "C" JNIEXPORT jstring JNICALL
Java_uk_hamdigital_engine_DigitalVoiceNative_nativeLastError(JNIEnv* env, jclass) {
    std::lock_guard<std::mutex> lock(g_lifecycleLock);
    return env->NewStringUTF(g_lastError.c_str());
}

extern "C" JNIEXPORT jint JNICALL
Java_uk_hamdigital_engine_DigitalVoiceNative_nativeAccessCode(JNIEnv*, jclass) {
    if (!g_running.load() || !g_session.exists()) return -1;
    dsd_state* state = g_session.state();
    const auto kind = static_cast<ModeKind>(g_modeKind.load(std::memory_order_relaxed));
    int code = -1;
    if (kind == ModeKind::Dmr) {
        code = static_cast<int>(__atomic_load_n(&state->dmr_color_code, __ATOMIC_RELAXED));
        if (code > 15) code = -1;
    } else if (kind == ModeKind::Nxdn) {
        code = static_cast<int>(__atomic_load_n(&state->nxdn_last_ran, __ATOMIC_RELAXED));
    } else if (kind == ModeKind::P25) {
        code = __atomic_load_n(&state->nac, __ATOMIC_RELAXED);
    } else if (kind == ModeKind::M17) {
        code = static_cast<int>(__atomic_load_n(&state->m17_can, __ATOMIC_RELAXED));
    } else if (kind == ModeKind::Dpmr) {
        code = static_cast<int>(__atomic_load_n(&state->dpmr_color_code, __ATOMIC_RELAXED));
    }
    return code >= 0 ? code : -1;
}

extern "C" JNIEXPORT jboolean JNICALL
Java_uk_hamdigital_engine_DigitalVoiceNative_nativeIsRunning(JNIEnv*, jclass) {
    return (g_running.load() && g_ready.load()) ? JNI_TRUE : JNI_FALSE;
}

extern "C" JNIEXPORT jint JNICALL
Java_uk_hamdigital_engine_DigitalVoiceNative_nativeStop(JNIEnv*, jclass) {
    std::lock_guard<std::mutex> control(g_controlLock);
    if (!stopEngine()) {
        std::lock_guard<std::mutex> lifecycle(g_lifecycleLock);
        g_lastError = "DSD-neo did not stop within the safety window";
        return kError;
    }
    return kOk;
}

