// Ingresso su Android: SDLActivity carica libmain.so e chiama SDL_main con gli argomenti di
// GT4Activity.getArguments() (core.elf, --disc, --window, --game-dir, --memcard). Il main del
// ricompilatore (host/main.cpp) è compilato come ps2_host_main. stdout e stderr vanno nel log
// di Android (logcat, etichetta GT4).
#include <SDL.h>
#include <android/log.h>

#include <cstdio>
#include <thread>
#include <unistd.h>

int ps2_host_main(int argc, char **argv);

namespace {
void log_pipe() {
    int fds[2];
    if (pipe(fds) != 0) return;
    setvbuf(stdout, nullptr, _IOLBF, 0);
    setvbuf(stderr, nullptr, _IONBF, 0);
    dup2(fds[1], STDOUT_FILENO);
    dup2(fds[1], STDERR_FILENO);
    std::thread([fd = fds[0]] {
        char line[1024];
        std::size_t n = 0;
        char c;
        while (read(fd, &c, 1) == 1) {
            if (c == '\n' || n == sizeof line - 1) {
                line[n] = 0;
                __android_log_write(ANDROID_LOG_INFO, "GT4", line);
                n = 0;
                if (c == '\n') continue;
            }
            line[n++] = c;
        }
    }).detach();
}
}  // namespace

extern "C" __attribute__((visibility("default"))) int SDL_main(int argc, char *argv[]) {
    log_pipe();
    // solo orizzontale: con la finestra ridimensionabile SDL lascerebbe ruotare anche in verticale
    SDL_SetHint(SDL_HINT_ORIENTATIONS, "LandscapeLeft LandscapeRight");
    for (int i = 0; i < argc; ++i) std::fprintf(stderr, "[android] argv[%d] = %s\n", i, argv[i]);
    return ps2_host_main(argc, argv);
}
