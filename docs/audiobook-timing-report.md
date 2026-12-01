# Audiobook flow timing report

Measured on 22 November 2026. This report gives the time that each audiobook action takes, the time that people tolerate, and the changes that closed the gaps.

## Test setup

- Device: Android 15 (API 35) emulator, Pixel 7 profile, arm64, 4 GB RAM, on an Apple Silicon Mac with 16 GB RAM.
- Build: debug APK. A release build is faster, because it is optimized.
- Test books: two copyrighted sample books that the owner supplied for private testing. They are not named here. They are the "sample EPUB" (1.2 MB, 42 chapters) and the "sample PDF" (5.8 MB, 290 pages). Two test audiobooks were made with macOS `say`.
- Method: the app writes one `RavenTiming` log line at each step (`features/ebook/src/main/kotlin/voice/features/ebook/Timing.kt`). You read them with `adb logcat -s RavenTiming`. The log lines contain no book titles or book text. Actions without a log line were timed with screen reads, which have a floor of about 2.2 seconds.

The emulator runs arm64 code directly on the Mac's processor. Phones can be faster or slower. Measure again on a low-end phone before release.

## Tolerance limits used

| Limit | What people feel |
| --- | --- |
| 0.1 s | The result feels instant. |
| 1 s | The user notices a pause but keeps their train of thought. |
| 10 s | The longest wait that holds attention. A longer task needs a progress bar and a time estimate. |
| 5 s cold start | Android vitals counts a cold start of 5 s or more as excessive. |

The first three limits are the classic response-time limits from Nielsen. The last one is from Google Play's Android vitals.

## Results

| Action | Before | After | Tolerance target | Status |
| --- | --- | --- | --- | --- |
| Cold start of the app | 2.9 to 3.8 s (first launches) | 1.7 s (final build) | Under 5 s | Inside the limit, but check a release build |
| Import the sample EPUB | 0.31 s | Not changed | Under 1 s | Good |
| Import the sample PDF | 0.51 s | Not changed | Under 1 s | Good |
| Play a voice sample, model not downloaded | 2.1 s (streamed from Hugging Face) | 0.05 to 0.22 s (clip ships in the app) | Under 0.2 s | Fixed |
| Play a voice sample while other samples are being made | 15.2 s (waited for two Kokoro sentences) | 0.05 s | Under 0.2 s | Fixed |
| Play a voice sample that was already made | 0.02 to 0.14 s | 0.05 to 0.22 s | Under 0.2 s | Good |
| Preview while an audiobook plays | Both played at once (reported) | Book pauses, sample plays | Book pauses | Fixed and checked |
| Sample button after a streamed sample ended | Stayed on "Stop" and kept audio focus | Resets at the end of the clip | Resets | Fixed |
| Download the Phonon model (66 MB) | 32.6 s | Not changed | Progress bar with percent | Good |
| Download the Kokoro model (295 MB) | 44 s | Not changed | Progress bar with percent | Good |
| Load the Phonon model | 0.21 to 0.55 s | Loaded once while the sheet is open | Under 1 s | Good |
| Load the Kokoro model | 0.60 to 0.73 s | Loaded once while the sheet is open | Under 1 s | Good |
| Tap Generate until the progress screen shows | Lag reported | Shows in the same frame | Under 0.1 s | Fixed |
| Tap Generate until the chapter text is ready | Read every chapter first | 0.015 s (EPUB chapter), 0.051 s (10 PDF pages) | Under 1 s | Fixed |
| Tap Generate until the first audio is made | Not measured | 3.6 to 5.5 s | Under 10 s, with progress showing | Good |
| Time estimate before Generate | Not shown | Shown at once under the button | Before the user commits | Added |
| Make one chapter with Phonon (25,042 characters, 23.4 min of audio) | 498 s: 154 s speech, 340 s saving | 176 s: 0.04 s saving | Faster than listening time | Fixed, 2.8x faster |
| Kokoro speed on book text | 10.6 characters/s (0.73x real time) | 17.1 characters/s (1.16x real time) | Faster than listening time | Improved, still slow |
| Time estimate accuracy (Phonon chapter) | Said "Less than a minute" for 6 min | Within 20 s of the true time | Within 25% | Fixed |
| Mark an audiobook as Completed in All Books | Did not change | Moves to Completed on the first screen read | Under 1 s | Fixed |
| Remove from Library | Not available | Book leaves at once and stays out after a rescan | Under 1 s | Added |
| Swipe a card in Audiobook making | Not available | Card leaves and the work stops (CPU at 0%) | Under 1 s | Added |

### Time estimate check

These samples come from one Phonon chapter conversion.

| Time into the job | Screen said | True time left |
| --- | --- | --- |
| 10 s | About 3 min | 165 s |
| 96 s | About 1 min | 79 s |
| 131 s | Less than a minute | 44 s |

### Kokoro bucket size

Kokoro has one speed setting, `targetBucket`. These are measurements on the same chapter with the Heart voice.

| Bucket | Characters a second | Speed vs real time |
| --- | --- | --- |
| 64 (old value) | 10.6 | 0.73x |
| 128 (new value) | 17.1 | 1.16x |
| 256 | 15.6 | 1.04x |

## What changed

1. Saving a chapter used to run after all the speech, and it waited 10 ms for every 8 KB of audio. The encoder now takes audio during speech. It waits only if the codec has no work ready (`AacEncoder.kt`).
2. The 10 voice samples are short AAC clips inside the app, 328 KB in total. Previews play at once, work offline, and need no model download. Phone voices still make their sample on the phone.
3. Kokoro now uses bucket 128.
4. A loaded voice model stays ready for 90 seconds (`EnginePool.kt`). Opening the Make audiobook sheet loads the chosen voice's model in the background, and only once.
5. Generate reads only the chosen chapters. Chapter titles are kept in memory. Screens reread files only at the end of each chapter.
6. A chapter that is made again keeps its old audio until the new audio is complete. Before, stopping a second run deleted the chapter.
7. The sheet shows "Takes about N min with VOICE" before Generate. It uses each engine's measured speed.
8. Each voice, chapter and consent row in the sheet now responds to a tap anywhere on the row, with a 48 dp minimum height. Before, only the small radio button or checkbox worked.
9. The sheet stays open after a trip to Voices, and it keeps the chosen chapters.
10. With no saved voice, the sheet shows a "Choose a voice" button instead of the text "Save a voice first."
11. The Voices screen lost the search box and the model chips, because the list has only 10 voices. Each row names the needed download only once.
12. The library scan restarts only after the first and the last chapter. The other chapters join a scan that is already running.
13. "1 chapters" now reads "1 chapter".

## Open items before Play Store release

1. Kokoro makes audio at about real time on this emulator, but Phonon is about 8 times faster. A 25-minute Kokoro chapter takes about 25 minutes to make. Test the GPU model file (`kokoro_int8_gpu_fp16.litertlm`) on real phones, or show Phonon voices first.
2. Measure cold start on a release build with a baseline profile. The debug build took 2.9 to 3.8 s.
3. Repeat these measurements on a low-end phone with 3 to 4 GB of RAM.
4. Every timing log line is also written in release builds. The lines hold no personal data. If you want a quiet release log, limit them to debug builds.
5. The first audio of a conversion takes 3.6 to 5.5 s. The progress screen shows during that time, so this is acceptable. A shorter first chunk can make the progress bar start sooner.
