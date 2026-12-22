// Bancada de testes do motor: qualidade e velocidade dos modelos com o mesmo código do celular.
//   bancada asr <parakeet|whisper> <modelo> <threads> <lista.tsv: wav, texto de referência>
//   bancada llm <modelo> <rascunhador|-> <threads> <revisao.txt> <casos.tsv> [pasta-cache] [simples]
#include "asr.h"
#include "cpu.h"
#include "llm.h"

#include "ggml-backend.h"
#include "llama.h"
#include "parakeet.h"
#include "whisper.h"

#include <algorithm>
#include <chrono>
#include <cstdio>
#include <cstdlib>
#include <cstring>
#include <fstream>
#include <map>
#include <sstream>
#include <string>
#include <sys/resource.h>
#include <vector>

using namespace teclado;
using Clock = std::chrono::steady_clock;

static double ms(Clock::time_point t0) { return std::chrono::duration<double, std::milli>(Clock::now() - t0).count(); }
static double rss_mb() {
    rusage u{};
    getrusage(RUSAGE_SELF, &u);
    return u.ru_maxrss / 1024.0;
}

static std::vector<std::string> split(const std::string & s, char sep) {
    std::vector<std::string> out;
    std::string cur;
    std::istringstream in(s);
    while (std::getline(in, cur, sep)) out.push_back(cur);
    return out;
}

static std::string trim(std::string s) {
    while (!s.empty() && (s.back() == ' ' || s.back() == '\n' || s.back() == '\r')) s.pop_back();
    size_t i = 0;
    while (i < s.size() && (s[i] == ' ' || s[i] == '\n')) ++i;
    return s.substr(i);
}

static bool read_wav(const std::string & path, std::vector<float> & pcm) {
    std::ifstream f(path, std::ios::binary);
    std::vector<char> b((std::istreambuf_iterator<char>(f)), {});
    if (b.size() < 44 || std::memcmp(b.data(), "RIFF", 4) != 0) return false;
    size_t pos = 12;
    while (pos + 8 <= b.size()) {
        uint32_t size;
        std::memcpy(&size, &b[pos + 4], 4);
        if (std::memcmp(&b[pos], "data", 4) == 0) {
            const size_t n = std::min<size_t>(size, b.size() - pos - 8) / 2;
            pcm.resize(n);
            for (size_t i = 0; i < n; ++i) {
                int16_t v;
                std::memcpy(&v, &b[pos + 8 + i * 2], 2);
                pcm[i] = v / 32768.0f;
            }
            return true;
        }
        pos += 8 + size + (size & 1);
    }
    return false;
}

static std::vector<std::string> words(const std::string & s) {
    std::vector<std::string> out;
    std::string cur;
    for (size_t i = 0; i < s.size(); ++i) {
        unsigned char c = (unsigned char) s[i];
        if (c == 0xC3 && i + 1 < s.size()) { // letras acentuadas: maiúsculas viram minúsculas
            unsigned char d = (unsigned char) s[++i];
            if (d >= 0x80 && d <= 0x9E && d != 0x97) d += 0x20;
            cur.push_back((char) c);
            cur.push_back((char) d);
        } else if (isalnum(c) || c >= 0xC4) {
            cur.push_back((char) (c < 128 ? tolower(c) : c));
        } else if (!cur.empty()) {
            out.push_back(cur);
            cur.clear();
        }
    }
    if (!cur.empty()) out.push_back(cur);
    return out;
}

static int edits(const std::vector<std::string> & a, const std::vector<std::string> & b) {
    std::vector<int> prev(b.size() + 1), cur(b.size() + 1);
    for (size_t j = 0; j <= b.size(); ++j) prev[j] = (int) j;
    for (size_t i = 1; i <= a.size(); ++i) {
        cur[0] = (int) i;
        for (size_t j = 1; j <= b.size(); ++j) cur[j] = std::min({prev[j] + 1, cur[j - 1] + 1, prev[j - 1] + (a[i - 1] != b[j - 1])});
        std::swap(prev, cur);
    }
    return prev[b.size()];
}

static int run_asr(int argc, char ** argv) {
    if (argc < 6) return 2;
    const auto kind = std::string(argv[2]) == "parakeet" ? AsrModel::PARAKEET : AsrModel::WHISPER;
    auto t0 = Clock::now();
    AsrModel * m = AsrModel::load(argv[3], kind, atoi(argv[4]));
    if (m == nullptr) return 1;
    printf("carga %.0f ms\n", ms(t0));
    const bool show = argc > 6;
    std::ifstream list(argv[5]);
    std::string line;
    double audio = 0, spent = 0, worst = 0;
    int64_t ticket = 1;
    int errors = 0, total = 0, n = 0;
    while (std::getline(list, line)) {
        const auto f = split(line, '\t');
        std::vector<float> pcm;
        if (f.size() < 2 || !read_wav(f[0], pcm)) continue;
        AsrOptions o;
        if (kind == AsrModel::WHISPER) {
            o.prompt = "Olá, tudo bem? Esta é uma transcrição em português, com pontuação.";
            const int frames = (int) (pcm.size() / 320) + 128;
            o.audio_ctx = frames >= 1400 ? 0 : std::max(frames, 750);
        }
        t0 = Clock::now();
        const auto r = m->run(pcm.data(), (int) pcm.size(), o, ++ticket);
        const double t = ms(t0);
        const auto ref = words(f[1]), hyp = words(r.text);
        const int e = edits(ref, hyp);
        errors += e;
        total += (int) ref.size();
        audio += pcm.size() / 16000.0;
        spent += t;
        worst = std::max(worst, t);
        n++;
        if (show || e * 4 > (int) ref.size()) printf("  [%d/%zu] %.1fs em %.0fms\n    ref: %s\n    out: %s\n", e, ref.size(), pcm.size() / 16000.0, t, f[1].c_str(), r.text.c_str());
    }
    printf("RESUMO %s threads=%s frases=%d erro=%.2f%% audio=%.0fs tempo=%.1fs velocidade=%.1fx pior=%.0fms memoria=%.0fMB\n", argv[3], argv[4], n,
           100.0 * errors / std::max(1, total), audio, spent / 1000, audio * 1000 / spent, worst, rss_mb());
    delete m;
    return 0;
}

struct Prompts {
    std::string rules;
    std::map<std::string, std::pair<std::string, std::string>> styles; // abertura, regras extras
    std::vector<std::map<std::string, std::string>> examples;

    static Prompts load(const std::string & path) {
        Prompts p;
        std::ifstream in(path);
        std::string line, block, style;
        bool extra = false;
        while (std::getline(in, line)) {
            if (line.rfind("# ", 0) == 0 && block.empty()) continue;
            if (line.rfind("@@", 0) == 0) {
                const auto f = split(line.substr(2), ' ');
                block = f[0];
                style = f.size() > 1 ? f[1] : "";
                extra = false;
                if (block == "exemplo") p.examples.emplace_back();
                continue;
            }
            if (block == "regras") p.rules += line + "\n";
            if (block == "estilo") {
                if (line == "+") { extra = true; continue; }
                (extra ? p.styles[style].second : p.styles[style].first) += line + "\n";
            }
            if (block == "exemplo") {
                const size_t c = line.find(": ");
                if (c == std::string::npos) continue;
                std::string v = line.substr(c + 2);
                for (size_t i; (i = v.find("\\n")) != std::string::npos;) v.replace(i, 2, "\n");
                p.examples.back()[line.substr(0, c)] = v;
            }
        }
        return p;
    }

    static std::string user(const std::string & text, const std::string & vocab, const std::string & language) {
        return (language.empty() ? "" : "Idioma: " + language + "\n") + (vocab.empty() ? "" : "Vocabulário: " + vocab + "\n") + "<ditado>\n" + text + "\n</ditado>";
    }

    std::vector<Message> prefix(const std::string & style) const {
        std::vector<Message> m;
        const auto & s = styles.at(style);
        m.push_back({"system", trim(s.first) + "\n\n" + trim(rules) + "\n" + trim(s.second)});
        for (const auto & e : examples) {
            m.push_back({"user", user(e.at("entrada"), e.count("vocabulario") ? e.at("vocabulario") : "", e.count("idioma") ? e.at("idioma") : "")});
            m.push_back({"assistant", e.at(style)});
        }
        return m;
    }
};

static int run_llm(int argc, char ** argv) {
    if (argc < 7) return 2;
    const std::string drafter = std::string(argv[3]) == "-" ? "" : argv[3];
    const std::string cache   = argc > 7 && std::string(argv[7]) != "-" ? argv[7] : "";
    auto t0 = Clock::now();
    TextModel * m = TextModel::load(argv[2], drafter, cache, 4096, atoi(argv[4]));
    if (m == nullptr) return 1;
    printf("carga %.0f ms\n", ms(t0));
    if (argc > 8) {
        const std::string mode = argv[8];
        m->use_copy    = mode.find("simples") == std::string::npos && mode.find("semcopia") == std::string::npos;
        m->use_drafter = mode.find("simples") == std::string::npos && mode.find("semmtp") == std::string::npos;
    }
    const Prompts prompts = Prompts::load(argv[5]);
    std::ifstream cases(argv[6]);
    std::string line;
    int64_t ticket = 1;
    double prompt_ms = 0, out_ms = 0;
    int n = 0, tokens = 0, steps = 0, drafted = 0, accepted = 0, evals = 0;
    std::map<std::string, int> warmed;
    const bool quiet = argc > 9;
    while (std::getline(cases, line)) {
        if (line.empty() || line[0] == '#') continue;
        auto f = split(line, '\t');
        f.resize(5);
        const auto prefix = prompts.prefix(f[1]);
        t0 = Clock::now();
        const int how = m->warmup(prefix, ++ticket);
        if (!warmed.count(f[1])) {
            warmed[f[1]] = how;
            printf("instruções %s: %.0f ms (%s)\n", f[1].c_str(), ms(t0), warmed[f[1]] == 3 ? "do disco" : warmed[f[1]] == 1 ? "calculadas" : "?");
        }
        auto conv = prefix;
        conv.push_back({"user", Prompts::user(f[2], f[3], f[4])});
        std::string out;
        bool aborted = false;
        t0 = Clock::now();
        const bool ok = m->generate(conv, f[2], m->count_tokens(f[2]) * 2 + 64, ++ticket, nullptr, out, aborted);
        const double total = ms(t0);
        const auto & s = m->stats();
        n++;
        prompt_ms += s.prompt_ms;
        out_ms += s.output_ms;
        tokens += s.output_tokens;
        steps += s.steps;
        drafted += s.drafted;
        accepted += s.accepted;
        evals += s.prompt_eval;
        if (!quiet) printf("- %s (%s) %.0f ms, %d tokens em %d passos%s\n    %s\n    => %s\n", f[0].c_str(), f[1].c_str(), total, s.output_tokens, s.steps, ok ? "" : " FALHOU", f[2].c_str(), out.c_str());
    }
    printf("RESUMO %s mtp=%d threads=%s casos=%d tokens=%d tok/s=%.1f espera_media=%.0fms leitura=%.0fms(%.0f tok/s) passos=%d propostos=%d aceitos=%d memoria=%.0fMB\n",
           argv[2], !drafter.empty(), argv[4], n, tokens, tokens * 1000.0 / std::max(1.0, out_ms), (prompt_ms + out_ms) / std::max(1, n), prompt_ms / std::max(1, n),
           evals * 1000.0 / std::max(1.0, prompt_ms), steps, drafted, accepted, rss_mb());
    delete m;
    return 0;
}

static void quiet_log(ggml_log_level level, const char * text, void *) {
    if (level == GGML_LOG_LEVEL_ERROR) fputs(text, stderr);
}

int main(int argc, char ** argv) {
    llama_log_set(quiet_log, nullptr);
    whisper_log_set(quiet_log, nullptr);
    parakeet_log_set(quiet_log, nullptr);
    ggml_backend_load_all();
    llama_backend_init();
    int rc = 2;
    if (argc > 1 && std::string(argv[1]) == "asr") rc = run_asr(argc, argv);
    if (argc > 1 && std::string(argv[1]) == "llm") rc = run_llm(argc, argv);
    if (rc == 2) fprintf(stderr, "uso: bancada asr|llm … (veja o começo de bancada.cpp)\n");
    return rc;
}
