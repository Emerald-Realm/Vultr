# Audiobook chapter detection: investigation and plan

Investigation date: 21 November 2026. Working copy: `Vultr-audit/`, branch `codex/layout-refresh`. This document changes no production code.

Every claim carries one of three labels:

- [Fact] The code, a reproduction, or a cited source shows it.
- [Inference] The evidence points to it, but nothing proves it yet.
- [Recommendation] The proposed action.

## 1. Summary

[Fact] An audio file with no chapter marks from the scanner shows as one long chapter. In that case `Chapter.parseMarkData()` creates one mark that covers the whole file. Raven does not record why the marks are missing.

[Fact] Raven misses valid chapters in some files. Two parser defects are reproduced with sample files:

1. The MP4 chapter-track reader reads one title per chunk, not one title per sample. If an M4B file has only a QuickTime chapter track, and that track stores several chapters in one chunk, Raven finds one chapter. `ffprobe` finds all of them. A file made by `ffmpeg -movflags disable_chpl` shows this: `ffprobe` reports 3 chapters and Raven reports 1.
2. If the Nero `chpl` atom exists, Raven prefers it. That atom holds at most 255 chapters. A 300-chapter M4B made by FFmpeg gives Raven 255 chapters, and the last chapter absorbs the rest of the book.

[Fact] Raven does not re-read chapters after a parser fix. The chapter cache key is the file's last-modified time only. A corrected parser will not reach books that users already imported.

[Fact] Release builds install no log writer. Every chapter warning in the scanner disappears in production.

[Recommendation] Fix embedded extraction first (Phase 1). Then add a user-started, on-device long-silence analysis that creates a separate generated chapter set (Phase 2). Keep speech recognition as an optional later phase, limited to short windows around silence candidates (Phase 3).

## 2. Current behavior

### 2.1 Architecture and data flow

```
Folder picker (SAF tree or single file)
  -> MediaScanner.scan(folders)                      core/scanner/.../MediaScanner.kt
     -> for each book root: ChapterParser.parse(file) core/scanner/.../ChapterParser.kt
        -> for each audio file (recursive):
           ChapterRepo.getOrPut(id, lastModified)    core/data/api/.../repo/ChapterRepo.kt
             -> MediaAnalyzer.analyze(file)          core/scanner/.../MediaAnalyzer.kt
                - Media3 MetadataRetriever: duration + track metadata
                  (ID3 frames, Vorbis comments, MP4 mdta)
                - MP4/M4A/M4B: Mp4ChapterExtractor  core/scanner/.../mp4/
                - MKA/MKV: MatroskaMetaDataExtractor core/scanner/.../matroska/
             -> Chapter(id = file URI, duration, markData)  (Room table chapters2)
     -> BookParser.parseAndStore(...)                (Room table content2)
Playback and UI
  Chapter.chapterMarks (computed, not stored)        core/data/api/.../Chapter.kt
  -> VoicePlayer next/previous, end-of-chapter sleep timer
  -> BookPlayViewModel chapter dialog, BookDetailsViewModel list, mini player
```

Two terms matter in this code:

- A `Chapter` is one audio file. Its ID is the file URI. [Fact]
- A `ChapterMark` is one logical chapter inside that file. [Fact]

A book of 40 MP3 files therefore shows 40 chapters even with no metadata. A single M4B file shows chapters only after Raven parses its marks. [Fact] This explains why some books look split and some do not.

### 2.2 Import and file handling

| Question | Answer | Label |
| --- | --- | --- |
| Accepted extensions | `3gp aac awb flac imy m4a m4b mid mka mkv mp3 mp3package mp4 mpga mxmf oga ogg ogx opus ota rtttl rtx wav webm xmf`, from `core/data/api/.../SupportedAudioFormats.kt`. The check uses the file extension only. | Fact |
| Copied or referenced | Referenced. Raven stores the SAF document URI. It does not copy or change the file. | Fact |
| When metadata is read | During the library scan, once per file. The result goes into Room. | Fact |
| Libraries | Media3 1.10.0 (`media3-inspector` `MetadataRetriever`, `media3-extractor`), a custom MP4 box parser, and jebml for Matroska. No FFmpeg in the app. | Fact |
| Native modules | None for metadata. | Fact |

### 2.3 Chapter discovery by format

| Format | Source Raven reads | Code | Label |
| --- | --- | --- | --- |
| MP3 | ID3v2 `CHAP` frames, through Media3 `ChapterFrame` | `MediaAnalyzer.visitChapter` | Fact |
| MP3 | ID3v2 `CTOC` (table of contents) | Ignored. Marks are sorted by start time. | Fact |
| MP3 | OverDrive MediaMarkers (an ID3 `TXXX` frame) | Not read. Unknown `TXXX` frames go to a verbose log and are dropped. | Fact |
| M4A, M4B, MP4 | Nero `moov/udta/chpl` atom | `ChplVisitor`. Raven prefers this source. | Fact |
| M4A, M4B, MP4 | QuickTime chapter text track (`tref/chap`) | `ChapVisitor` + `ChapterTrackProcessor` | Fact |
| Ogg, Opus, FLAC | Vorbis comments `CHAPTERnnn` and `CHAPTERnnnNAME` | `MediaAnalyzer.visitVorbis`, `Metadata.Builder.build` | Fact |
| FLAC | `CUESHEET` metadata block | Not read | Fact |
| MKA, MKV | Matroska `Chapters/EditionEntry/ChapterAtom` | `MatroskaMetaDataExtractor`. Hidden and ordered editions are skipped. | Fact |
| WAV, AAC (ADTS), 3GP, others | None | No chapter source | Fact |
| Sidecar files (`.cue`, `chapters.txt`, JSON) | None | Not searched | Fact |

### 2.4 Chapter data model

[Fact] `Chapter` (Room table `chapters2`, DB version 62) stores `id`, `name`, `duration`, `fileLastModified`, and `markData: List<MarkData>`. `MarkData` holds `startMs` and `name`, and Room stores the list as JSON (`Converters.fromMarks`).

[Fact] Mark times are absolute offsets in milliseconds from the start of the audio file. Book position is `BookContent.currentChapter` (a file) plus `positionInChapter` (milliseconds into that file). Bookmarks store `chapterId` and `time` in the same frame.

[Fact] `Chapter.parseMarkData()` builds `chapterMarks` each time a `Chapter` object is created:

1. It drops marks with a negative start, or a start exactly 1 ms after another mark.
2. It removes duplicate start times and sorts by start.
3. If no marks are left, it returns one mark from 0 to `duration - 1` with the file title. This is the single-chapter fallback.
4. It forces the first mark to start at 0. Content before the first mark joins the first chapter.
5. Each end time is the next start minus 1 ms. The last mark ends at `duration - 1`. Marks that start after the file ends are dropped.

[Fact] End times in the source (ID3 `CHAP` end time, QuickTime sample durations, Matroska `ChapterTimeEnd`) are ignored. Gaps and overlaps are not reported.

[Fact] `ChapterRepo.getOrPut` returns the stored chapter while `fileLastModified` is unchanged. Nothing in the key records which parser version produced the marks.

### 2.5 Playback integration

[Fact] Chapter marks affect playback, not only display:

- `VoicePlayer.forceSeekToNext` and `forceSeekToPrevious` (`core/playback/.../VoicePlayer.kt`, lines 79 to 132) seek between marks inside the current file. They move to the next or previous file at the edges.
- `VoicePlayer.registerChapterMarkCallbacks` (line 337) registers an ExoPlayer message at every mark start. The end-of-chapter sleep timer and listening history use these messages.
- `BookPlayViewModel` shows progress inside the current mark. If the whole book has only one mark, it hides the chapter name (line 135).
- `BookPlayViewModel.onCurrentChapterClick` lists all marks of all files. `onChapterClick` seeks to `mark.startMs` in the right file.
- `BookDetailsViewModel` counts chapters as the sum of marks.

[Fact] Resume position, bookmarks, and completion use file plus offset. They do not depend on marks. A different mark set for the same file therefore does not move the user's position.

[Fact] `DurationInconsistenciesUpdater` corrects the stored duration from the player. It keeps `fileLastModified`, so it does not force a re-scan.

### 2.6 Step by step: a book with recognized chapters

1. The scanner finds `book.m4b` and calls `MediaAnalyzer.analyze`.
2. Media3 returns the duration and track metadata.
3. The extension is `m4b`, so `Mp4ChapterExtractor` walks the MP4 boxes.
4. A `chpl` atom is found. Its entries become `MarkData` items, and parsing stops.
5. `Chapter(markData = ...)` is stored in `chapters2`.
6. `chapterMarks` gives one mark per chapter. The UI lists them and the player seeks between them.

### 2.7 Step by step: a book without recognized chapters

1. Steps 1 to 3 are the same.
2. The box parser finds no `chpl` atom and no `tref/chap` reference. It returns an empty list. Or it finds a chapter track, and a defect from section 3 reduces it to one entry.
3. `Chapter(markData = [])` (or one entry) is stored.
4. `parseMarkData` returns one mark from 0 to the end of the file.
5. The chapter dialog has one entry. Next and previous have no inner target, so they move to the start of the file or to another file. The player hides the chapter name.
6. No log line explains this in a release build, and the UI does not say that chapter metadata is missing.

## 3. Root cause analysis

### 3.1 Reproduced defects

No Java runtime is installed on this machine, so the Kotlin tests did not run. I ported `Mp4BoxParser`, its visitors, and `ChapterTrackProcessor` line by line to Python. The port gives the same results as the existing test expectations for the three MP4 fixtures. This includes the known missing chapter in `auphonic_chapters_demo.m4a`. I then ran the port on new FFmpeg-made files. The scripts and fixtures are in the session scratchpad, listed in section 13.

| Sample | `ffprobe` chapters | Raven chapters | Cause | Label |
| --- | --- | --- | --- | --- |
| `chpl.m4a` (existing fixture) | 3 | 3 | `chpl` present | Fact |
| `auphonic_chapters_demo.m4a` (existing fixture) | 9 | 8 | Chapter track chunk 1 holds 2 samples. The second title is lost. The test comment says "for some reason only this one is missing". | Fact |
| `nochpl.m4b` (FFmpeg, `-movflags disable_chpl`) | 3 | 1 | Chapter track has 3 samples in 1 chunk. Raven reads 1 title. | Fact |
| `many.m4b` (FFmpeg, 300 chapters) | 300 | 255 | `chpl` holds 255 entries. Raven prefers it over the complete chapter track. | Fact |
| `none.m4b` (FFmpeg, `-map_chapters -1`) | 0 | 0 | No chapter metadata | Fact |

Defect A: one title per chunk. [Fact] `ChapterTrackProcessor` (`core/scanner/.../mp4/ChapterTrackProcessor.kt`, lines 43 to 58) reads one text sample at each chunk offset. It then sums the durations of all samples in that chunk into one chapter. The MP4 sample table allows many samples per chunk (`stsc`). FFmpeg writes all chapter samples into one chunk: the `stsc` table of the text track in every FFmpeg fixture here has one entry with all samples. Any M4B that relies on the chapter track alone becomes one long chapter.

Defect B: `chpl` limit. [Fact] FFmpeg reads the `chpl` chapter count as one byte (`nb_chapters = avio_r8(pb)` in `mov_read_chpl`). FFmpeg wrote 255 entries for a 300-chapter book. Raven stops at the first non-empty `chpl` and never looks at the chapter track. [Inference] Large books (long series omnibus editions) are the files most likely to hit this.

### 3.2 Defects found in the code but not reproduced

| Defect | Location | Effect | Label |
| --- | --- | --- | --- |
| `co64` (64-bit chunk offset box) is not read. Only `stco` is visited. | `StcoVisitor`, `Mp4BoxParser` | For a file that uses `co64` on any track, the per-track lists shift, and the chapter track lookup fails or reads the wrong track. FFmpeg switches to `co64` for offsets past 4 GiB. | Fact (code), Inference (effect) |
| Track lookup uses `trackId - 1` as the list index. | `ChapterTrackProcessor` lines 20 to 39 | This assumes track IDs equal `trak` order and that every `trak` has every box. Not guaranteed by the format. | Fact (code), Inference (effect) |
| `chpl` version 0 start is read as 32 bits. | `ChplVisitor` line 34 | FFmpeg reads 64 bits for every version. Version 0 files get wrong times. FFmpeg writes version 1, so this is rare. | Fact |
| ID3 `CHAP` without a `TIT2` sub-frame is dropped. | `MediaAnalyzer.visitChapter` | The ID3 chapter addendum only recommends `TIT2`. Untitled chapters vanish. | Fact |
| A `CHAP` with both `TIT2` and `TIT3` adds two marks at one start. The second is removed later. | same | Harmless today, but fragile. | Fact |
| Source end times are ignored. | `Chapter.parseMarkData` | Gaps between chapters join the previous chapter. Not a cause of one long chapter. | Fact |
| Ordered Matroska editions are skipped entirely. | `MatroskaMetaDataExtractor.readEdition` | Files that use only an ordered edition show one chapter. | Fact |
| An ID3v2 tag at the end of an MP3 file | Media3 MP3 extractor | [Inference] Media3 reads the leading tag. An appended tag with `CHAP` frames is likely missed. A sample file is necessary to make sure. | Inference |

### 3.3 Silent failure paths

- [Fact] Release builds install no `LogWriter`. `app/build.gradle.kts` adds `core:logging:debug` with `debugImplementation` only. All `Logger.w` and `Logger.e` calls in the scanner are lost in production.
- [Fact] `Mp4ChapterExtractor.extractChapters` catches every exception and returns an empty list.
- [Fact] `MediaAnalyzer.parseMatroskaMetaData` catches `MatroskaParseException` and keeps going without chapters.
- [Fact] `MediaAnalyzer.retrieveDurationAndTrackGroups` returns `null` on any error. The file is then left out of the book completely.
- [Fact] `MediaScanner.scan` catches every exception per book and logs it.
- [Fact] Nothing stores the result of chapter detection. Raven cannot tell "no metadata" from "metadata that failed to parse".

### 3.4 Classification of the symptom

| Possible cause | Status |
| --- | --- |
| The source has no chapter markers | Possible. Raven falls back to one mark per file. [Fact] |
| Markers exist in a format Raven does not parse | Shown for FLAC cue sheets, OverDrive MediaMarkers, ordered Matroska editions, and sidecar files. [Fact] |
| Metadata present but ignored | Shown for QuickTime chapter tracks with several samples per chunk, and books over 255 chapters. [Fact] |
| Parser or timestamp bug | Shown (defect A). Likely for `co64` files and `chpl` version 0. |
| UI or persistence issue | One persistence issue: stale cache after parser changes. No case found where marks are stored but not shown. [Fact] |

[Inference] The specific affected book is most likely an M4B with a QuickTime chapter track and no `chpl` atom. That is the only reproduced path where a file with real chapters shows exactly one. The real file is necessary to make sure. Section 12 gives the commands.

## 4. Research findings

### 4.1 Standards and metadata structures

| Structure | Where | Notes | Source |
| --- | --- | --- | --- |
| QuickTime chapter track | MP4/M4B: the audio `trak` has `tref/chap` pointing at a text track. Each text sample is one chapter. Sample durations give the chapter lengths. | The format Apple uses. Titles are per sample, not per chunk. | [Apple AVFoundation, presenting chapter markers](https://developer.apple.com/documentation/avfoundation/presenting-chapter-markers.md) |
| Nero `chpl` atom | `moov/udta/chpl` | One-byte count (at most 255), 64-bit start in 100 ns units, title of at most 255 bytes, no end time. | [FFmpeg `mov.c` source](https://ffmpeg.org/doxygen/7.1/mov_8c_source.html), [FFmpeg patch "mov: Read nero chapters"](https://lists.mplayerhq.hu/pipermail/ffmpeg-devel/2010-April/081096.html) |
| ID3v2 `CHAP` and `CTOC` | MP3 (ID3v2.3 and 2.4) | `CHAP` has start and end time, optional byte offsets, and sub-frames. `TIT2` is recommended, not required. `CHAP` frames with no `CTOC` are allowed. | [ID3v2 Chapters 1.0 (mutagen mirror)](https://mutagen-specs.readthedocs.io/en/latest/id3/id3v2-chapters-1.0.html), [id3.org developer information](https://id3.org/Developer_Information) |
| Media3 ID3 classes | Android | Media3 decodes `CHAP` into `ChapterFrame` and `CTOC` into `ChapterTocFrame`. | [ChapterFrame](https://developer.android.com/reference/androidx/media3/extractor/metadata/id3/ChapterFrame), [ChapterTocFrame](https://developer.android.com/reference/androidx/media3/extractor/metadata/id3/ChapterTocFrame) |
| Vorbis comment chapter extension | Ogg Vorbis, Opus, FLAC | `CHAPTER001=00:00:00.000`, `CHAPTER001NAME=Title`. Start times only. | [Xiph wiki, Chapter Extension](https://wiki.xiph.org/Chapter_Extension) |
| Matroska chapters | MKA/MKV | Editions, nested atoms, start and end times in ns, multi-language names, ordered editions. | Existing Raven fixtures and parser |
| Cue sheet | `.cue` sidecar, FLAC `CUESHEET` block | `FILE` plus `TRACK`/`INDEX 01 mm:ss:ff` (75 frames per second). Players usually accept only single-file cue sheets for a single file. | [BTR AMP chapters docs](https://www.btrlabs.com/docs/chapters/) |
| OverDrive MediaMarkers | XML in an ID3 `TXXX` frame of MP3 files from OverDrive | Audiobookshelf and Smart AudioBook Player read it. | [Audiobookshelf parser mirror](https://git.sudo.is/mirrors/audiobookshelf/src/branch/master/server/utils/parsers/parseOverdriveMediaMarkers.js) |
| Libby `openbook.json` | Sidecar from Libby downloads | Smart AudioBook Player lists it as a chapter source. | [Smart AudioBook Player 10.6.5 release notes](https://apkmirror.com/apk/alex-kravchenko/smart-audiobook-player/smart-audiobook-player-10-6-5-release) |
| Podcast JSON chapters | Remote JSON file for podcasts | Not an audiobook sidecar. Low relevance. | [Podcast namespace](https://github.com/Podcastindex-org/podcast-namespace) |

Source quality: FFmpeg source, Apple and Android reference pages, and the Xiph wiki are primary. The ID3 addendum was read through a mirror and mailing list posts. The `chpl` atom has no public specification, so FFmpeg's reader is the de facto reference.

### 4.2 Players and libraries

| Product | What it does with chapters | Local or cloud | Relevance to Raven | Evidence |
| --- | --- | --- | --- | --- |
| FFmpeg / FFprobe | Reads `chpl`, QuickTime chapter tracks, ID3 `CHAP`, Vorbis chapters, Matroska. Has `silencedetect`. Can turn off `chpl` writing with `-movflags disable_chpl`. | Local | Reference behavior and a test oracle. Shipping it in the app adds native size and LGPL/GPL build choices. Not needed for Phase 1. | [FFmpeg source](https://ffmpeg.org/doxygen/7.1/mov_8c_source.html), [silencedetect docs](https://ayosec.github.io/ffmpeg-filters-docs/7.1/Filters/Audio/silencedetect.html) (verified source) |
| Media3 (already in Raven) | Decodes ID3 `CHAP`/`CTOC` and Vorbis comments into `Format.metadata`. Decodes audio through `MediaCodec`. | Local | Already present. Can provide the decoded PCM for silence analysis. | Android reference (verified) |
| Audiobookshelf | Reads embedded chapters with ffprobe, parses OverDrive MediaMarkers, offers a chapter editor, and looks up chapters through the Audnexus API. | Server-side local, lookup is cloud | The MediaMarkers parser is a useful model. The editor and cloud lookup conflict with Raven's constraints. | [ABS ffprobe guide](https://www.audiobookshelf.org/guides/ffprobe/), [ABS docs](https://www.audiobookshelf.org/docs), parser source (verified) |
| BookPlayer (iOS) | Plays M4B chapters. Store listing mentions OverDrive marker support. | Local | [Inference] It probably uses AVFoundation chapter groups. I did not read its code, so this is unverified. | [App Store listing](https://apps.apple.com/gb/app/bookplayer/id1138219998) (behavior only) |
| Smart AudioBook Player | Release notes list MP3, OverDrive, Ogg, Opus, cue and `openbook.json` chapters. | Local | Shows that cue and Libby sidecars matter to users. Closed source. | Release notes (behavior only) |
| Listen Audiobook Player | No primary source found on its chapter handling. One forum post shows it reading QuickTime chapter titles in an M4B. | Unknown | Low. | [Mp3tag forum](https://community.mp3tag.de/t/deleting-quicktime-chapter-titles-in-an-m4b/58292) (anecdotal) |
| m4b-tool | `chapters --adjust-by-silence` moves existing chapter marks to nearby silences. `--max-chapter-length` adds sub-chapters to long tracks. | Local | Precedent for silence used to place boundaries. It writes to the file, which Raven must not do. | [m4b-tool README](https://github.com/sandreas/m4b-tool) (verified source) |
| Chapterize-Audiobooks | Uses Vosk (later faster-whisper in a PR) to find the spoken word "chapter", then splits with FFmpeg. Vosk gives word times every 2 to 3 seconds. The PR notes Whisper segment times can be about 30 s from the word. | Local | Precedent for spoken-marker detection. It splits files, which Raven must not do. | [GitHub repo](https://github.com/patrickenfuego/Chapterize-Audiobooks), [PR 26](https://github-three-lyart.vercel.app/patrickenfuego/Chapterize-Audiobooks/pull/26) |
| ABChapterize, Whisper Audiobook Splitter, chapterize-whisper | Whisper-based search for spoken chapter announcements. | Local | Same idea, desktop-class compute. | [ABChapterize](https://github.com/Inguiotar/ABChapterize/releases), [chapterize-whisper](https://pypi.org/project/chapterize-whisper/) (project pages, not audited) |
| Mutagen | Python tag library. Reads ID3 `CHAP`/`CTOC`. | Local | Not usable in an Android app. Useful for fixtures. | Spec mirror above |

I found no player that keeps a separate, switchable generated chapter set next to the embedded one. [Fact for the sources read, not a full survey]

### 4.3 Local speech and audio models

| Tool | Size | License | Notes | Source |
| --- | --- | --- | --- | --- |
| Vosk `vosk-model-small-en-us-0.15` | About 40 MB | Apache 2.0 | Described by Vosk as a model for Android. Supports word timestamps and a restricted word list. | [Vosk models](https://alphacephei.com/vosk/models) |
| whisper.cpp tiny | 75 MiB (f16), 31 MiB (q5_1) | MIT | Runtime memory figures in the README differ (about 273 to 390 MB). 99 languages but weaker per-word timing. | [whisper.cpp models](https://huggingface.co/ggerganov/whisper.cpp) |
| Silero VAD (voice activity detection) | About 1 to 2 MB | MIT per upstream mirrors. One fork shows another license, so make sure that the upstream license is MIT before use. | Detects speech or non-speech in 16 kHz audio. | [silero-vad on PyPI](https://pypi.org/project/silero-vad/) |

## 5. Options comparison

| Method | Expected gain | Cost | Risk | Verdict |
| --- | --- | --- | --- | --- |
| A. Fix embedded extraction | Recovers real titles and times for files that have them. Fixes the reproduced cases. | Low. Pure Kotlin, no new dependency. | Low. Fixtures exist. | Do first |
| E. Sidecar files (`.cue`, FFmetadata, `chapters.txt`, `openbook.json`) and OverDrive MediaMarkers | Real chapters for files from those workflows. | Low to medium. Parsers are simple. SAF access to sibling files is the hard part. | Matching the wrong file. | Do in Phase 1b |
| B. Long-silence analysis | Plausible boundaries for books with clear chapter pauses. No titles. | Medium. One full decode per file. No new dependency. | False boundaries in books with dramatic pauses. Missed boundaries in books with short pauses. | Do in Phase 2, user-started |
| C. Speech recognition of "Chapter N" | Supports or rejects silence candidates and gives titles. | Medium to high. 30 to 75 MB model, native library, language limits. | Language coverage, model download, battery. | Phase 3. Build it only after Phase 2 data shows a need |
| D. Music, soundscape, embedding analysis | Helps produced audiobooks with music stings. | High. Needs a classifier model and tuning. | Fragile across recording styles. | Do not build now |
| Fixed-length sections (every N minutes) | Navigation only. | Very low. | Looks like chapters but is not. | Do not build. It creates false structure. |

## 6. Recommended approach

[Recommendation] Use this order. It changes the proposed sequence in two places.

1. Inspect the file and identify the container by content, not only by extension.
2. Extract every embedded chapter source the container can hold. Pick the best one by completeness, not by a fixed priority (see 8.2).
3. Clean the result: sort, remove duplicates, drop marks outside the duration, record gaps and overlaps.
4. If the file has no valid embedded chapters, look for a sidecar file with the same base name in the same folder.
5. Store a detection result per file: the source used, the mark count, and the reason for an empty result.
6. If no source gives more than one mark for a long file, show "No chapter markers in this file" and a "Generate chapters" action.
7. On user request, run the silence analysis as a resumable background job.
8. (Phase 3, optional) Run speech recognition only on short windows after the best silence candidates.
9. Build a generated chapter index, store it with its provenance, and show a preview.
10. Let the user choose the generated set or keep the original set. Store the choice per book.
11. Never write to the audio file. Keep position, bookmarks, and history in file-plus-offset form, so they survive every switch.

Two changes from the proposed sequence:

- Sidecar search moves into the import scan, before "no chapters" is decided. A cue sheet next to the file is stronger evidence than any analysis.
- The "no chapters" state is stored with a reason. This makes support possible without logs and gives the UI a correct message.

## 7. Proposed UX

[Recommendation]

- Book details and the chapter dialog show the chapter source in one short line: "Chapters from the book file", "Chapters from book.cue", or "Chapters generated from long pauses".
- When a long single-file book has no recognized chapters, the chapter dialog says "This file has no chapter markers." It offers one button: "Generate chapters". Show the button for files over 30 minutes only.
- The job runs in the background with a progress notification and a cancel action. The book stays playable.
- When the job ends, Raven shows a preview: count, each section start time and length, and the method. The actions are "Use these chapters" and "Not now".
- If both sets exist, the chapter dialog shows a two-option switch at the top: "Book" and "Generated". If only one set exists, no switch appears.
- Silence-only titles are "Section 1", "Section 2", and so on. If a speech pass hears a spoken chapter number, the title is "Chapter N". Otherwise it stays "Section N". Original titles are never replaced.
- If the analysis finds no clear structure, Raven says "Raven found no clear chapter breaks in this book" and stores no set. It does not show a percentage. A confidence number is false precision here.
- "Generate again" replaces the generated set only. The original set is never touched.
- No manual create, rename, or move actions.

Rationale: I found no product with switchable chapter sets. A two-option switch in the existing chapter dialog keeps the choice where the user already looks for chapters, and adds no new screen.

## 8. Technical design

### 8.1 Data model

[Recommendation] Keep `chapters2.markData` as the original (embedded or sidecar) set. Add one table for generated sets and two fields elsewhere.

```kotlin
// New fields on Chapter (chapters2). Migration 62 -> 63.
val markSource: MarkSource        // EMBEDDED_CHPL, EMBEDDED_QT_TRACK, ID3_CHAP, VORBIS, MATROSKA,
                                  // SIDECAR_CUE, SIDECAR_FFMETADATA, OVERDRIVE, NONE
val markParseStatus: ParseStatus  // OK, NONE_FOUND, PARSE_ERROR, UNSUPPORTED
val parserVersion: Int            // bump to force re-parse of every stored chapter

// New table: one generated index per audio file.
@Entity(tableName = "generatedChapterIndex")
data class GeneratedChapterIndex(
  @PrimaryKey val chapterId: ChapterId,   // the audio file
  val bookId: BookId,
  val status: AnalysisStatus,             // QUEUED, RUNNING, COMPLETED, NO_STRUCTURE, FAILED, CANCELLED
  val algorithm: String,                  // "silence"
  val algorithmVersion: Int,
  val parametersJson: String,             // thresholds actually used, per file
  val marks: List<GeneratedMark>,         // startMs (absolute in file), title, evidence
  val sourceLastModified: Instant,        // invalidate when the file changes
  val sourceDurationMs: Long,
  val progressMs: Long,                   // resume point
  val createdAt: Instant,
  val failureReason: String?,
)

// New field on BookContent (content2).
val chapterSetSelection: ChapterSetSelection = ChapterSetSelection.Original  // or Generated
```

`GeneratedMark.evidence` stores measured facts, for example the silence length in ms and whether speech found the word "chapter". It does not store a made-up score.

[Recommendation] Resolve the active marks in one place. Today five call sites read `chapter.chapterMarks` directly, including `VoicePlayer` through `chapterRepo.get`. Add a `ChapterMarksResolver`, or build `Book` with the selected marks in `BookRepository`. Route `VoicePlayer`, `BookPlayViewModel`, `BookDetailsViewModel`, `HistoryViewModel`, and `Book.currentMark` through it. After each change of selection, `VoicePlayer.registerChapterMarkCallbacks` must register the boundaries again.

Because all positions are file plus offset, switching sets moves no position, bookmark, or history entry. [Fact, from section 2.5]

### 8.2 Phase 1 parser changes

1. Read QuickTime chapter text per sample: walk `stsc`, `stsz`, and `stco`/`co64` to get each sample's offset and size, then read the 2-byte length and title per sample. Use `stts` for per-sample start times. If an `elst` edit list exists, add its media offset.
2. Read `co64` as well as `stco`.
3. Key all track tables by `tkhd` track ID, not by list position.
4. Read every chapter source, then pick: if the QuickTime track has more entries than `chpl` (the 255 case), use the track. Otherwise use `chpl`. Log both counts.
5. `chpl`: read 64-bit starts for every version, as FFmpeg does.
6. ID3 `CHAP`: keep untitled chapters with a generated title. If a `CTOC` frame exists, use its order. Use only `TIT2` as the title.
7. Matroska: if no plain edition exists, read the default ordered edition.
8. Add `parserVersion` to the cache check in `ChapterRepo.getOrPut`, so a parser change re-parses existing books once.
9. Install a small release `LogWriter` that keeps the last scan's warnings in a file, and add the per-file `markParseStatus`. No network reporting.
10. Optional in Phase 1b: OverDrive MediaMarkers, FLAC `CUESHEET`, and sidecars (`<name>.cue`, `<name>.chapters.txt` in FFmetadata or mp4chaps style, Libby `openbook.json`).

Sidecar discovery: only look in the same folder as the audio file, through the SAF tree Raven already holds. Match by base name. Accept a cue sheet only for the audio file that its `FILE` line names. For `SingleFile` imports Raven has no folder access, so sidecars are not available there. [Fact for the folder model, Inference for SAF limits on single-file grants]

### 8.3 Phase 2 silence analysis algorithm

1. Decode with Media3 or `MediaExtractor` plus `MediaCodec`. Downmix to mono.
2. Compute loudness (RMS in dBFS) for each 50 ms frame. Store the result as one byte per frame in a cache file. A 40-hour book needs about 2.9 million frames, so the envelope is about 3 MB. [Fact, arithmetic]
3. Write the envelope in chunks and store `progressMs` after each chunk. A cancelled or killed job resumes from the last chunk.
4. Estimate the noise floor per book from the envelope, for example the 5th percentile of frame loudness. Set the silence threshold a fixed margin above it (start at 6 dB, tune on samples). This adapts to room tone and to quiet or loud recordings, where a fixed −45 dB fails.
5. Find silent runs of at least 1.0 s. Merge runs separated by less than 0.3 s of sound.
6. Pick boundaries:
   - Chapter pauses are usually the longest pauses in a book. Rank runs by length.
   - Keep only runs much longer than the book's normal paragraph pause. A starting rule: longer than the 99th percentile of all runs, and at least 2 s.
   - Enforce a minimum section length (start at 4 minutes) by keeping the longest run in any 4-minute window.
   - If a section is longer than 90 minutes, do not force a split. Report it as is.
7. Decide whether there is structure. If fewer than 2 runs pass, or the pause lengths show no clear gap between paragraph pauses and candidate pauses, return `NO_STRUCTURE`.
8. Place each boundary 0.3 s before the end of the silence, so playback starts just before the first word.
9. Store parameters, algorithm version, and per-mark evidence.

Thresholds vary by book, because steps 4 and 6 come from that book's own statistics. Expose no threshold control to users. Because the envelope is cached, a later algorithm version can re-run steps 4 to 9 in milliseconds without a new decode.

I tested `silencedetect` on a spoken sample built with macOS `say`. It had 1.0 s pauses inside chapters and 3.5 s pauses between them. With a 0.5 s minimum, FFmpeg found all four pauses. With a 2 s minimum, it found only the two chapter pauses. [Fact for this synthetic sample only] Real narration has room tone and breaths, so the adaptive threshold in step 4 is needed. [Inference]

### 8.4 Phase 3 speech pass (optional)

[Recommendation] Build this phase only after Phase 2 field tests show many wrong or missing boundaries.

- Transcribe only a 15 s window after each of the best 2N candidates, where N is the expected chapter count. For 60 candidates this is 15 minutes of audio for the whole book.
- Use Vosk with a restricted word list ("chapter", "part", "book", "prologue", "epilogue", "introduction", number words). It is 40 MB, Apache 2.0, and gives word times every few seconds.
- Download the model only after the user asks, with a clear size message. Do not bundle it. English first, other languages as separate downloads.
- Speech evidence keeps or removes candidates and supplies titles such as "Chapter 12". It never invents boundaries far from a pause.

Whisper tiny gives better language coverage but costs more memory, and per-word timing is weaker. Chapterize-Audiobooks moved away from exact Whisper times for this reason.

### 8.5 Platform

- Raven is Android-only today. Core modules are partly Kotlin Multiplatform. Keep envelope analysis and boundary selection in `commonMain` as pure Kotlin. Keep decoding behind an interface in `androidMain`. A future iOS app can supply decoding through `AVAssetReader`. [Recommendation]
- Run the job with WorkManager as a long-running worker with a foreground notification. On Android 15 and later, `dataSync` and `mediaProcessing` foreground services have a 6-hour limit in 24 hours while the app is in the background. The job must stop cleanly at the limit and resume later. [Source: [Android foreground service timeouts](https://developer.android.com/develop/background-work/services/fgs/timeout)]
- Pause analysis while audio plays from the same file, or run at low priority, to avoid playback stutter. [Recommendation]
- No FFmpeg is needed. Media3 already decodes every supported format.

## 9. Performance and privacy

| Item | Estimate | Label |
| --- | --- | --- |
| Desktop decode plus `silencedetect`, 1-hour 128 kbps stereo AAC, Apple Silicon, one thread | 2.3 s wall time, nearly all decode | Fact (measured) |
| Phone decode speed | Not measured. Assume 10 to 40 s per hour of audio on a mid-range phone. A published anecdote reports `MediaCodec` much slower than FFmpeg for AAC, so measure before promising times. | Inference |
| 10-hour book | About 2 to 7 minutes | Inference |
| 20-hour book | About 3 to 13 minutes | Inference |
| 40-hour book | About 7 to 27 minutes | Inference |
| Multi-pass cost | Only one decode. Later passes read the 3 MB envelope. | Fact (design) |
| Memory | Streaming decode buffers plus the envelope. Under 20 MB. | Inference |
| Storage | Envelope about 72 KB per hour. Mark lists are a few KB. | Fact (arithmetic) |
| Battery and heat | One full decode, similar to fast playback. Run with a progress notification. Offer to wait for the charger. | Inference |
| App size | Phase 1 and 2: no new dependency. Phase 3: 40 MB model download plus a native library (several MB per ABI). | Fact (model size), Inference (library) |
| Licenses | Raven is GPLv3. Vosk (Apache 2.0), whisper.cpp (MIT), and Silero VAD (MIT, make sure that upstream agrees) are compatible with GPLv3. | Fact (licenses), Recommendation (license source) |
| Privacy | All analysis on device. No audio, transcript, or metadata leaves the device. No cloud lookup such as Audnexus. | Recommendation |
| Offline | Phases 1 and 2 work fully offline. Phase 3 needs one model download, then works offline. | Fact (design) |
| Hard files | Variable bitrate and unusual sample rates: decoding to PCM handles them. Corrupt sections: catch decoder errors, skip forward, record the gap, and finish with the rest. | Recommendation |

## 10. Implementation plan

| Phase | Scope | Complexity | Depends on |
| --- | --- | --- | --- |
| 1a | MP4 per-sample chapter track, `co64`, track-ID keying, best-source choice, `chpl` v0, ID3 `CHAP` fixes, Matroska ordered editions. Parser version in the cache key. Detection status per file. Release scan log. Fixtures and tests. | Medium (3 to 5 days) | None |
| 1b | Sidecars and OverDrive MediaMarkers, FLAC `CUESHEET`. | Medium (3 to 4 days) | 1a data model |
| 2 | Envelope decoder, boundary selection, WorkManager job, `generatedChapterIndex` table, preview screen, "Generate chapters" action. | High (2 to 3 weeks) | 1a |
| 4 (merged into 2) | Chapter set switch, resolver for all mark call sites, re-registration of player boundary messages. | Medium (1 week) | 2 |
| 3 | Optional speech pass with downloadable Vosk model. | High (2 to 3 weeks) | 2, plus field data |

[Recommendation] Ship Phase 1a alone first. It fixes the reproduced defects with no UI change, and the parser version bump repairs already imported books.

## 11. Test plan

Unit tests run in `core:scanner` and `core:data` with Robolectric, as the existing tests do. Fixtures are made with FFmpeg scripts kept next to them, like `create_chpl_m4a.sh`.

| Scenario | Fixture | Expected result |
| --- | --- | --- |
| M4B with `chpl` and chapter track | `ffmpeg ... -map_chapters 1` | Original chapters with titles and times, matching `ffprobe`. |
| M4B with chapter track only, several samples per chunk | `-movflags disable_chpl` | All chapters found. Today: 1. |
| M4B with 300 chapters | FFmpeg, 300 entries | 300 chapters. Today: 255. |
| M4B with `co64` | Synthetic file with `co64` box | Chapters found. |
| Existing `auphonic_chapters_demo.m4a` | existing | 9 chapters. Update the test that expects 8. |
| M4B with no chapter metadata | `-map_chapters -1` | Status `NONE_FOUND`. One mark. "Generate chapters" offered. No claim that chapters exist. |
| MP3 with ID3 `CHAP`/`CTOC` | FFmpeg `-id3v2_version 3` | Original chapters. |
| MP3 `CHAP` without `TIT2` | Mutagen-built fixture | Chapters kept with generated titles. |
| MP3 with no metadata | plain encode | Generation offered. |
| Corrupt `chpl` or truncated `stts` | Byte-edited fixture | Parse status `PARSE_ERROR`. File imports and plays. |
| Cue sidecar | `book.m4b` + `book.cue` | Sidecar chapters, source shown as the cue file. |
| Cue sidecar naming another file | `FILE` mismatch | Ignored. |
| Parser version bump | Stored chapter with old version | Re-parsed once on next scan. |
| Long file with clear 3 s chapter pauses | Synthetic speech built with `say` | Silence sections at each long pause, none at 1 s pauses. |
| Frequent short pauses | Synthetic, many 0.8 to 1.5 s pauses | No section shorter than the minimum. Short pauses ignored. |
| Music and dramatic pauses | Synthetic or licensed sample | Sections no shorter than the minimum. Pause outliers only. |
| No structure | Continuous speech, no long pauses | `NO_STRUCTURE`. No set stored. Message shown. |
| Spoken "Chapter N" (Phase 3) | `say` sample | Titles "Chapter N" on candidates where speech found a chapter number. |
| 40-hour file | Generated long file (on-device test) | Bounded memory. Progress stored. Resumes after process kill. |
| Cancel and resume | Instrumented test | Status `CANCELLED`, then resumes from `progressMs`. |
| File changed after analysis | Touch the file | Generated set marked stale and not used. |
| Switch original and generated | `BookPlayViewModel` test with Molecule and Turbine | Chapter list, next and previous, and sleep timer use the selected set. Position and bookmarks unchanged. Source file bytes unchanged (hash check). |
| Single set only | Either set alone | No switch shown. |

Acceptance criteria for Phase 1a: every MP4 fixture gives the same chapter count and starts (within 1 ms) as `ffprobe -show_chapters`. No existing test regresses except the documented `auphonic` change.

## 12. Open questions

1. Which file is the affected book? Run these commands on it and share the output (no audio needed):

```bash
ffprobe -v error -show_chapters -show_entries format=format_name,duration -of json "book.m4b"
```

```bash
ffprobe -v error -show_entries stream=index,codec_type,codec_name:stream_tags=handler_name -of csv=p=0 "book.m4b"
```

2. Does the affected file have a `chpl` atom, a `co64` box, or several chapter samples per chunk? The dump script in section 13 answers this.
3. Was the book imported before or after any parser change? If before, the stale cache keeps the old result.
4. What decode speed does `MediaCodec` reach on Raven's lowest supported device? This sets the time estimates in section 9.
5. Which languages matter for a speech pass? This decides whether Phase 3 is worth its size.
6. Are OverDrive, Libby, or cue-sheet books common among Raven users? This sets the priority of Phase 1b.
7. Is a generated set needed for multi-file books, or only for single long files? The design supports both, but the UI is simpler with one file.

## 13. Reproduction material

These files are in the session scratchpad, not in the repository. They are temporary and a reboot can delete them. Phase 1a will move the fixtures into `core/scanner/src/androidHostTest/resources` with their FFmpeg scripts.

- `/private/tmp/claude-501/-Users-praiseoyegoke-Documents-Incursion-Raven/85cef8de-cf55-4bd8-aee6-68ee1506d3e8/scratchpad/raven_mp4_port.py` (Python port of Raven's MP4 chapter parser)
- `/private/tmp/claude-501/-Users-praiseoyegoke-Documents-Incursion-Raven/85cef8de-cf55-4bd8-aee6-68ee1506d3e8/scratchpad/mp4dump.py` (box dump: `chpl`, `tref/chap`, `stsc`, `stco`/`co64`)
- `/private/tmp/claude-501/-Users-praiseoyegoke-Documents-Incursion-Raven/85cef8de-cf55-4bd8-aee6-68ee1506d3e8/scratchpad/fx/` (`nochpl.m4b`, `qt_only.m4b`, `many.m4b`, `none.m4b`, `chap.mp3`, `story.m4b`, `hour.m4b`)

## 14. Implementation status (branch `feature/chapters-ebooks-badges`)

Phase 1a and a first version of Phase 2 are in the code. Unit tests cover the parser and the pause detector. Nobody tested them on a device yet.

| Item | Status |
| --- | --- |
| Per-sample QuickTime chapter tracks, `co64`, track lookup by `tkhd` ID | Done. Tests: `chapter_track_only.m4b`, `chapters_300.m4b`, `auphonic_chapters_demo.m4a` (now 9 of 9). |
| `chpl` version 0 read as 64-bit, truncated atoms kept | Done |
| Chapter track preferred over a shorter `chpl` list | Done |
| ID3 `CHAP` without `TIT2` kept, `TIT2` only as title | Done. Test: `id3_chapters.mp3`. |
| `CHAPTER_PARSER_VERSION` in the cache check | Done. Existing books are parsed again once on the next scan. |
| Chapter repository as one shared instance | Done. Before, each user of `ChapterRepoImpl` had its own cache. |
| Generated chapters stored apart from the original chapters (`generatedMarkData`, `useGeneratedMarks`) | Done. Database version 63, automatic migration. |
| Edit details: "Reprocess chapters", "Find from long pauses", preview with Save or Discard, switch between the two sets | Done |
| Long-pause detector with a per-book threshold and grouping of similar long pauses | Done. Tests in `SilenceChapterDetectorTest`. |
| Resumable loudness cache, one decode per file | Done |
| Player boundaries refresh after a chapter change | Done |
| Foreground service for long scans | Not done. The scan runs in an app-wide coroutine. Android can stop it while the app is in the background. |
| Sidecar files, OverDrive markers, FLAC cue sheets, Matroska ordered editions | Not done (Phase 1b) |
| Speech recognition | Not done (Phase 3) |
