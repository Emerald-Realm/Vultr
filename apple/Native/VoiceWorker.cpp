// One process per voice session. Only model paths and a speaker ID go in argv.
// Requests are UTF-8 preceded by a 32-bit byte count. Responses are the sample
// rate, a 32-bit frame count and mono Float32 PCM, all little-endian on arm64.
#include <cstdio>
#include <cstdlib>
#include <string>
#include <vector>
#include "c-api.h"
extern "C" {
#include "ptts.h"
}

static bool collect(const float *samples, size_t count, void *context) {
    auto &pcm = *static_cast<std::vector<float> *>(context);
    pcm.insert(pcm.end(), samples, samples + count);
    return true;
}

int main(int argc, char **argv) {
    if (argc != 6) return 1;
    PttsHandle *phonon = nullptr;
    const SherpaOnnxOfflineTts *piper = nullptr;
    const std::string directory = argv[1], model = argv[2];
    const std::string tokens = directory + "/tokens.txt";
    if (model.empty()) {
        phonon = ptts_new(directory.c_str(), PTTS_UNIT_CPU, "en");
        if (!phonon || !ptts_set_voice(phonon, argv[3])) return 2;
    } else {
        SherpaOnnxOfflineTtsConfig config{};
        config.model.vits.model = model.c_str();
        config.model.vits.tokens = tokens.c_str();
        config.model.vits.data_dir = argv[4];
        config.model.provider = "cpu";
        config.model.num_threads = 2;
        config.max_num_sentences = 2;
        piper = SherpaOnnxCreateOfflineTts(&config);
        if (!piper) return 3;
    }
    uint32_t bytes;
    while (fread(&bytes, sizeof(bytes), 1, stdin) == 1) {
        if (bytes > 16384) return 4;
        std::string text(bytes, '\0');
        if (fread(text.data(), 1, bytes, stdin) != bytes) return 4;
        std::vector<float> pcm;
        uint32_t rate = 24000;
        if (phonon) {
            PttsResult result{};
            if (!ptts_speak(phonon, text.c_str(), collect, &pcm, &result)) return 5;
        } else {
            auto *audio = SherpaOnnxOfflineTtsGenerate(piper, text.c_str(), atoi(argv[3]), atof(argv[5]));
            if (!audio || audio->n <= 0) return 6;
            rate = audio->sample_rate;
            collect(audio->samples, audio->n, &pcm);
            SherpaOnnxDestroyOfflineTtsGeneratedAudio(audio);
        }
        uint32_t frames = pcm.size();
        if (!frames || fwrite(&rate, 4, 1, stdout) != 1 || fwrite(&frames, 4, 1, stdout) != 1 ||
            fwrite(pcm.data(), 4, frames, stdout) != frames || fflush(stdout)) return 7;
    }
    if (phonon) ptts_free(phonon);
    if (piper) SherpaOnnxDestroyOfflineTts(piper);
    return 0;
}
