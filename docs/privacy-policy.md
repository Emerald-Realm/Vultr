---
title: Privacy Policy
permalink: /privacy-policy/
---

# Privacy Policy

**Last updated: December 31, 2026**

This Privacy Policy describes how the **Raven Audiobook Player** app ("Raven", "the app") handles your information. Raven is free, open-source software published by **Emerald Realm** ("we", "us").

## The short version

**Raven does not collect, store, or share any personal data.** There are no user accounts, no analytics, no advertising, no trackers, and no third-party data-collection SDKs. Everything about your library — your audiobooks, e-books, playback and reading positions, bookmarks, generated audiobooks, and settings — stays on your device.

## Information we collect

**None.** Raven does not gather your identity, your device identifiers, your location, your usage, or any analytics. We have no servers that receive your data. The only network requests Raven makes are the optional online lookups described under "Internet access" below, which go directly from your device to the named third-party services.

## Your audiobooks and app data

Your audiobook files, playback positions, bookmarks, covers, and preferences are stored **only on your device** (and in your device backups if you have enabled Android system backup). We never transmit them anywhere.

## E-books and documents

When you import a book to read (EPUB, PDF, Word, text, RTF, HTML or Markdown), Raven reads the file from where you keep it, using the access you grant in Android's file picker. Raven does not upload it anywhere.

Raven reads the text from your own file and does not keep a second copy of the book. It stores the cover image, your reading position, your reading history and your reading settings **on your device only**, in the app's private storage. Removing the app removes them.

## Text-to-speech audiobooks

When you choose to make an audiobook from a book, Raven turns its text into speech **on your device**, with a voice model you downloaded or with your phone's own speech engine. If you choose a phone voice, the text goes to that engine (for example Google's Speech Services); Raven lists only phone voices that work offline, and the engine's maker's privacy policy applies to it.

The audio files Raven creates are stored in the app's private storage and appear in your Audiobook Library. Raven never uploads them.

## Voice downloads

Raven makes audiobooks with voice models, such as Phonon and Piper, which you download inside the app. A download happens only when you tap it. Raven then requests the model files from **Hugging Face** (huggingface.co), and that service receives your device's IP address and basic request information under its own privacy policy. No account, book text or personal data is sent. Voice samples ship inside the app, so playing a sample needs no connection.

Captions in the audiobook player show what the narrator says. They need one more download from **Hugging Face**, which also happens only when you tap it. Raven then turns the speech in your audiobook files into text on your device. It does not use the microphone, and no audio or text leaves your device. Raven keeps the finished text in its private storage, and you can delete it in Settings › Voices.

After a model is downloaded, every audiobook is made on your device, without an internet connection.

## Chapter detection

When you ask Raven to reprocess chapters or to find chapters from long pauses, Raven analyses the audio **on your device**. It never changes, uploads, or splits your audio file. It stores only the chapter times and a small loudness summary in the app's private storage.

## Internet access

Raven requests the `INTERNET` permission for optional features: cover search, description lookup, and voice and caption downloads (described above). Raven never contacts these services on its own; each request happens only when you start the feature.

- **Online cover search.** When you search for a cover image, the title or search term you type is sent to the public image-search provider (DuckDuckGo) to return results. If it gives no results, the same words go to **Open Library** (Internet Archive), and its covers are shown.
- **Book description lookup.** When you open the description editor for a book, Raven looks up a description for that book. The book's title and author, as they appear in your library, are sent to:
  - **Google Books** (Google LLC), using an API key that identifies the Raven app, not you. Google's handling of this request is covered by the [Google Privacy Policy](https://policies.google.com/privacy).
  - **Open Library** (Internet Archive). See the [Internet Archive terms of use and privacy policy](https://archive.org/about/terms.php).

  A suggested description is shown to you and is saved only if you choose to save it. Descriptions you write or save stay on your device.

No account, device identifier or other personal information is attached to these requests. As with any internet request, the service you contact receives your device's IP address and basic request information, and handles it under its own privacy policy. If you never use these features, Raven makes no network calls for content.

## Permissions and why they are used

- **Internet / Network state** — optional online cover search, book description lookup, and voice and caption downloads only (see above).
- **Foreground service / media playback** — to keep playing audio and show media controls while the app is in the background.
- **Wake lock** — to keep playback running with the screen off.
- **Ignore battery optimizations** (optional, only if you grant it) — to prevent the system from stopping long playback sessions.

Raven does **not** request location, contacts, microphone, camera, or an advertising ID.

## Data sharing

We do not sell, rent, or share any data, because we do not collect any. The only information that leaves your device is what you send by choosing to use online cover search or description lookup, as described above.

## Children

Raven is suitable for all ages and does not knowingly collect any information from anyone, including children.

## Changes to this policy

If this policy changes, we will update this page and the "Last updated" date above. Because the app collects no data, any changes will be minor and informational.

## Contact

Questions about privacy? Open an issue at <https://github.com/Emerald-Realm/Vultr/issues>.
