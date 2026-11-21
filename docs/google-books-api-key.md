# Google Books API key

The book description editor searches Google Books and Open Library. Open Library needs no key. Google Books runs on a shared quota without a key, and that quota is often used up, so release builds should include a key.

The key is compiled into the APK. Anyone can extract it from a published app, so treat it as a restricted app identifier, not a secret password. Its restrictions are what stop anyone else from using it. Keep it out of git anyway, so it can be rotated without rewriting history.

## Current setup

- Google Cloud project: `raven-audiobook-player`, owned by the same Google account as the Play Console developer account.
- Key name: `Raven Android - Books API (Nov 2026)`.
- API restriction: Books API only.
- Android restriction: package `io.github.emeraldrealm.raven` with the Play app signing certificate (SHA-1 `34:DC:D8:86:AF:A3:66:F2:0D:F4:5E:8B:DA:6B:CC:C3:3C:9F:0C:EB`) and the upload certificate (SHA-1 `30:7C:5D:87:16:4C:3F:2B:40:36:8E:A7:CE:AA:8A:7C:03:C6:A4:16`). Certificate fingerprints are public; they are safe to keep here.
- Debug builds use a different certificate, so Google refuses their requests and they fall back to Open Library. Add the debug SHA-1 to the key only if you need Google results while debugging.

## Where the key lives

The build reads the key, in this order, from:

1. the Gradle property `raven.googleBooksApiKey` (for example `-Praven.googleBooksApiKey=...` on the command line);
2. `googleBooksApiKey=...` in `local.properties` at the repository root (ignored by git);
3. the environment variable `GOOGLE_BOOKS_API_KEY` (for CI, from a repository secret).

With no key, the app still works: Google Books requests fall back to the shared quota, and Open Library continues to supply suggestions.

Never put the key in a tracked file, a commit message, an issue, a build log or a screenshot. Before pushing, check that no Google key is tracked:

```bash
git grep -nE 'AIza[0-9A-Za-z_-]{35}' $(git rev-list --all) -- . ':!*.apk' ':!*.aab' || echo "No Google API keys in history"
```

## Create the key

1. In the Google Cloud console, select the project used for Raven.
2. Open **APIs & Services → Library**, find **Books API**, and enable it.
3. Open **APIs & Services → Credentials → Create credentials → API key**.
4. Edit the new key:
   - Name: `Raven Android – Books API (<month year>)`, so old and new keys are easy to tell apart.
   - **Application restrictions → Android apps**: package `io.github.emeraldrealm.raven` with the SHA-1 fingerprint of each signing certificate that ships the app. For Play releases, add the **app signing key** SHA-1 from Play Console → Test and release → App integrity, and the upload key SHA-1 for directly installed release APKs.
   - **API restrictions → Restrict key → Books API** only.
5. Add the key to `local.properties` and build.

Print a local keystore's SHA-1 with:

```bash
keytool -list -v -keystore <path-to-keystore> -alias <alias>
```

Android-app restrictions require the request to come from the app with matching headers. Raven sends the package name and signing-certificate SHA-1 with each Google Books request, so a restricted key keeps working.

## Rotate the key

Rotate on a schedule (for example yearly), whenever someone with console access leaves, or immediately if the key is misused.

1. Create a new key with the same restrictions (steps above). Do not delete the old key yet.
2. Replace the value in `local.properties` (and in the CI secret, if you use one).
3. Build, test the description editor on a device, and release the new version.
4. Wait until most users have updated. Older app versions still send the old key; once it is deleted, they lose Google Books suggestions but keep Open Library ones.
5. Delete the old key under **APIs & Services → Credentials**.

### If the key is misused

Quota spikes in **APIs & Services → Books API → Metrics** that do not match Raven's usage mean someone else is using the key.

1. Check that both restrictions are still in place, and tighten them if not.
2. Create a new restricted key and ship a release with it straight away.
3. Delete the old key without waiting. Older app versions will fall back to Open Library.

If a key was ever committed, deleting it from history does not make it safe again: delete the key in the console as well.
