// One process per voice session: RavenVoice <model folder> <voice id>.
// Requests are UTF-8 preceded by a 32-bit byte count. Responses are a 32-bit frame count and
// mono Float32 PCM at 24 kHz, all little-endian on arm64, in the order of the requests.
// Several requests can wait at once. One reader per thread takes the next one.
#include <algorithm>
#include <condition_variable>
#include <cstdio>
#include <cstdlib>
#include <deque>
#include <future>
#include <mutex>
#include <optional>
#include <string>
#include <thread>
#include <vector>
extern "C" {
#include "ptts.h"
}

using Audio = std::vector<float>;

struct Request {
    std::string text;
    std::promise<Audio> audio;
};

template <typename Item> class Queue {
  public:
    void push(Item item) {
        { std::lock_guard<std::mutex> hold(lock); items.push_back(std::move(item)); }
        changed.notify_one();
    }
    void close() {
        { std::lock_guard<std::mutex> hold(lock); closed = true; }
        changed.notify_all();
    }
    std::optional<Item> pop() {
        std::unique_lock<std::mutex> hold(lock);
        changed.wait(hold, [this] { return closed || !items.empty(); });
        if (items.empty()) return std::nullopt;
        Item item = std::move(items.front());
        items.pop_front();
        return item;
    }

  private:
    std::mutex lock;
    std::condition_variable changed;
    std::deque<Item> items;
    bool closed = false;
};

static bool collect(const float *samples, size_t count, void *context) {
    auto &pcm = *static_cast<Audio *>(context);
    pcm.insert(pcm.end(), samples, samples + count);
    return true;
}

static void speak(PttsHandle *reader, Queue<Request> &requests) {
    while (auto request = requests.pop()) {
        Audio pcm;
        PttsResult result{};
        if (!ptts_speak(reader, request->text.c_str(), collect, &pcm, &result)) pcm.clear();
        request->audio.set_value(std::move(pcm));
    }
    ptts_free(reader);
}

static bool readText(std::string &text) {
    uint32_t bytes;
    if (fread(&bytes, sizeof(bytes), 1, stdin) != 1 || bytes > 16384) return false;
    text.resize(bytes);
    return fread(text.data(), 1, bytes, stdin) == bytes;
}

static bool writeAudio(const Audio &pcm) {
    const uint32_t frames = pcm.size();
    return frames && fwrite(&frames, 4, 1, stdout) == 1 &&
           fwrite(pcm.data(), 4, frames, stdout) == frames && !fflush(stdout);
}

int main(int argc, char **argv) {
    if (argc != 3) return 1;
    // Each reader stays on its own thread. Without this, every one of them uses all the cores.
    setenv("RAYON_NUM_THREADS", "1", 1);
    setenv("PTTS_INLINE", "1", 1);
    PttsHandle *first = ptts_new(argv[1], PTTS_UNIT_CPU, "en");
    if (!first || !ptts_set_voice(first, argv[2])) return 2;
    std::vector<PttsHandle *> readers{first};
    while (readers.size() < std::clamp(std::thread::hardware_concurrency() / 2, 1u, 4u)) {
        PttsHandle *reader = ptts_fork(first);
        if (!reader) break;
        readers.push_back(reader);
    }
    Queue<Request> requests;
    Queue<std::future<Audio>> answers;
    std::vector<std::thread> threads;
    for (auto reader : readers) threads.emplace_back(speak, reader, std::ref(requests));
    std::thread writer([&answers] {
        while (auto answer = answers.pop()) {
            if (!writeAudio(answer->get())) _Exit(3);
        }
    });
    std::string text;
    while (readText(text)) {
        Request request{text, {}};
        answers.push(request.audio.get_future());
        requests.push(std::move(request));
    }
    requests.close();
    answers.close();
    for (auto &thread : threads) thread.join();
    writer.join();
    return 0;
}
