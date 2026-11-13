#include "android_touch.hpp"

#include <ps2/video.hpp>

#include <android/performance_hint.h>
#include <dirent.h>
#include <jni.h>
#include <unistd.h>

#include <chrono>
#include <cstdio>
#include <cstdlib>
#include <cstring>
#include <string>
#include <vector>

#include <algorithm>
#include <atomic>
#include <cmath>

namespace {
// tasti nell'ordine dei bit del controller PS2 (window.cpp: kSelect = bit 0 ... kSquare = bit 15)
std::atomic<std::uint32_t> g_buttons{0};
// sterzo da -1 (tutto a sinistra) a 1 (tutto a destra), in millesimi; la levetta destra per la visuale
// analogico sullo schermo (levetta sinistra), da -1 a 1 in millesimi; quando lo si tocca ha la precedenza sul giroscopio
std::atomic<int> g_steer{0}, g_stick_x{0}, g_stick_y{0};
std::atomic<bool> g_steer_on{false}, g_stick_on{false};

std::uint8_t to_axis(int thousandths) {
    const int v = 128 + static_cast<int>(std::lround(std::clamp(thousandths, -1000, 1000) * 127 / 1000.0));
    return static_cast<std::uint8_t>(std::clamp(v, 0, 255));
}
}  // namespace

namespace ps2::android {

void read_touch(std::uint16_t &pressed, std::uint8_t &lx, std::uint8_t &ly, std::uint8_t &rx, std::uint8_t &ry, std::uint8_t &l2,
                std::uint8_t &r2) {
    (void)rx, (void)ry, (void)l2, (void)r2;
    pressed |= static_cast<std::uint16_t>(g_buttons.load(std::memory_order_relaxed));
    if (lx != 0x80 || ly != 0x80) return;  // un controller vero o la tastiera muovono già la levetta
    if (g_stick_on.load(std::memory_order_relaxed)) {
        lx = to_axis(g_stick_x.load(std::memory_order_relaxed));
        ly = to_axis(g_stick_y.load(std::memory_order_relaxed));
    } else if (g_steer_on.load(std::memory_order_relaxed)) {
        lx = to_axis(g_steer.load(std::memory_order_relaxed));
    }
}

void frame_hint() {
    using Clock = std::chrono::steady_clock;
    static APerformanceHintSession *session = nullptr;
    static int frames = 0;
    static Clock::time_point last;
    static bool off = std::getenv("GT4_NO_HINT") != nullptr;
    if (off) return;
    const Clock::time_point now = Clock::now();
    if (!session) {
        // dopo 2 secondi tutti i thread del motore esistono
        if (++frames < 120) {
            last = now;
            return;
        }
        std::vector<int32_t> tids;
        if (DIR *d = opendir("/proc/self/task")) {
            while (dirent *e = readdir(d)) {
                if (e->d_name[0] == '.') continue;
                char path[64], name[32] = {};
                std::snprintf(path, sizeof path, "/proc/self/task/%s/comm", e->d_name);
                if (std::FILE *f = std::fopen(path, "r")) {
                    if (std::fgets(name, sizeof name, f) && std::strncmp(name, "ps2 ", 4) == 0 && std::strncmp(name, "ps2 log", 7) != 0 &&
                        std::strncmp(name, "ps2 watchdog", 12) != 0)
                        tids.push_back(std::atoi(e->d_name));
                    std::fclose(f);
                }
            }
            closedir(d);
        }
        APerformanceHintManager *manager = APerformanceHint_getManager();
        if (manager && !tids.empty()) session = APerformanceHint_createSession(manager, tids.data(), tids.size(), 16'666'667);
        std::fprintf(stderr, "[android] ADPF: %s, %zu thread del motore\n", session ? "sessione aperta" : "non disponibile", tids.size());
        if (!session) off = true;
        last = now;
        return;
    }
    const auto ns = std::chrono::duration_cast<std::chrono::nanoseconds>(now - last).count();
    last = now;
    if (ns > 0 && ns < 1'000'000'000) APerformanceHint_reportActualWorkDuration(session, ns);
}

}  // namespace ps2::android

extern "C" {

// com.gt4recomp.android.TouchOverlay.nativeSetPad(int buttons, boolean steerOn, float steer, boolean stickOn, float stickX, float stickY)
JNIEXPORT void JNICALL Java_com_gt4recomp_android_TouchOverlay_nativeSetPad(JNIEnv *, jclass, jint buttons, jboolean steer_on, jfloat steer,
                                                                             jboolean stick_on, jfloat stick_x, jfloat stick_y) {
    g_buttons.store(static_cast<std::uint32_t>(buttons) & 0xFFFFu, std::memory_order_relaxed);
    g_steer_on.store(steer_on != JNI_FALSE, std::memory_order_relaxed);
    g_steer.store(static_cast<int>(std::lround(steer * 1000.0f)), std::memory_order_relaxed);
    g_stick_x.store(static_cast<int>(std::lround(stick_x * 1000.0f)), std::memory_order_relaxed);
    g_stick_y.store(static_cast<int>(std::lround(stick_y * 1000.0f)), std::memory_order_relaxed);
    g_stick_on.store(stick_on != JNI_FALSE, std::memory_order_relaxed);
}

// menu di debug: FPS mostrati, tetto agli FPS (0 = nessuno), filtro dell'immagine (indice dei look di window.cpp: 0 crisp ... 5 sharp_edges)
float ps2_shown_fps();
void ps2_set_fps_cap(int cap);

JNIEXPORT jfloat JNICALL Java_com_gt4recomp_android_TouchOverlay_nativeShownFps(JNIEnv *, jclass) {
    return ps2_shown_fps();
}

JNIEXPORT void JNICALL Java_com_gt4recomp_android_TouchOverlay_nativeSetFpsCap(JNIEnv *, jclass, jint cap) {
    ps2_set_fps_cap(cap);
}

JNIEXPORT void JNICALL Java_com_gt4recomp_android_TouchOverlay_nativeSetLook(JNIEnv *, jclass, jint look) {
    if (look >= 0 && look < 6) ps2::set_video_options(static_cast<std::uint32_t>(look));
}

}  // extern "C"
