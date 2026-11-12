// Ingresso su Android: SDLActivity carica libmain.so e chiama SDL_main con gli argomenti di
// GT4Activity.getArguments() (core.elf, --disc, --window, --game-dir, --memcard). Il main del
// ricompilatore (host/main.cpp) è compilato come ps2_host_main. stdout e stderr vanno nel log
// di Android (logcat, etichetta GT4).
#include <SDL.h>
#include <android/log.h>

#include <cstdio>
#include <cstdlib>
#include <fstream>
#include <string>
#include <vector>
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

// Prove senza ricompilare: nella cartella del gioco (--game-dir) env.txt dà variabili d'ambiente (KEY=VALUE per riga) e
// args.txt argomenti in più (uno per riga, es. --load-state e newest). Righe vuote e con # ignorate.
std::vector<std::string> read_lines(const std::string &path) {
    std::vector<std::string> out;
    std::ifstream in(path);
    for (std::string line; std::getline(in, line);) {
        while (!line.empty() && (line.back() == '\r' || line.back() == ' ')) line.pop_back();
        if (!line.empty() && line[0] != '#') out.push_back(line);
    }
    return out;
}

extern "C" __attribute__((visibility("default"))) int SDL_main(int argc, char *argv[]) {
    log_pipe();
    // solo orizzontale: con la finestra ridimensionabile SDL lascerebbe ruotare anche in verticale
    SDL_SetHint(SDL_HINT_ORIENTATIONS, "LandscapeLeft LandscapeRight");
    std::string game_dir;
    for (int i = 1; i + 1 < argc; ++i)
        if (std::string(argv[i]) == "--game-dir") game_dir = argv[i + 1];
    static std::vector<std::string> extra;
    // telefono: un'immagine sì e una no (30 al secondo a velocità piena); env.txt con PS2_FRAMESKIP=0 lo toglie
    setenv("PS2_FRAMESKIP", "1", 0);
    // il filtro 'sharp_edges' (predefinito sul PC) costa molto alla GPU del telefono: 'crisp' è il più leggero
    setenv("PS2_LOOK", "crisp", 0);
    if (!game_dir.empty()) {
        for (const std::string &kv : read_lines(game_dir + "/env.txt")) {
            const auto eq = kv.find('=');
            if (eq == std::string::npos) continue;
            setenv(kv.substr(0, eq).c_str(), kv.substr(eq + 1).c_str(), 1);
            std::fprintf(stderr, "[android] env %s\n", kv.c_str());
        }
        extra = read_lines(game_dir + "/args.txt");
    }
    static std::vector<char *> args(argv, argv + argc);
    for (std::string &a : extra) args.push_back(a.data());
    args.push_back(nullptr);
    const int n = static_cast<int>(args.size()) - 1;
    for (int i = 0; i < n; ++i) std::fprintf(stderr, "[android] argv[%d] = %s\n", i, args[i]);
    return ps2_host_main(n, args.data());
}
