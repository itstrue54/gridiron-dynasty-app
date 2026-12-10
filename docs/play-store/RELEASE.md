# Releasing to Google Play

Everything here that needs a password or an account is yours to do. Nothing
secret is ever committed: `keystore.properties` and keystores are gitignored.

## 1. Create an upload key (once, and keep it safe)

```bash
keytool -genkeypair -v -keystore upload-key.jks -alias upload -keyalg RSA -keysize 4096 -validity 10000
```

Keep `upload-key.jks` and its passwords somewhere backed up and private. Play
App Signing holds the real signing key; this upload key can be reset through
Play support if lost, but it is a slow process.

## 2. Point the build at it

Create `keystore.properties` in the repository root (it is gitignored):

```properties
storeFile=upload-key.jks
storePassword=...
keyAlias=upload
keyPassword=...
```

## 3. Build the signed bundle

```bash
./gradlew :app:bundleRelease
```

The bundle is `app/build/outputs/bundle/release/app-release.aab`. Without
`keystore.properties` the same command builds an unsigned bundle, which Play
will not accept.

Before each release, raise `versionCode` in `app/build.gradle.kts` (Play
rejects a code it has seen) and set `versionName`.

## 4. In Play Console

1. Create the app. Default language English, **Paid**, no ads. A paid app
   can later be made free, but a free one can never be made paid - and a
   paid app made free cannot go back.
2. **App content**
   - Privacy policy: https://itstrue54.github.io/fourth-and-forever/ (see
     *Hosting the privacy policy* below).
   - Contact email: amfootballsimtext@gmail.com.
   - Data safety: **no data collected, no data shared.** The app declares no
     permissions and makes no network requests. Android's own backup may copy
     the saves and settings to the player's Google account
     (`res/xml/data_extraction_rules.xml`), but that goes to the player, not
     to the developer. Check the form's help text on backups when you fill it
     in.
   - Ads: none. Target audience: 13+ (a sports management game; no content
     concerns, but it is not designed for children).
   - Content rating: complete the questionnaire. No violence beyond sport, no
     user interaction, no purchases - expect Everyone / PEGI 3.
3. **Store listing**: copy from `listing.md`. Assets needed:
   - app icon: `assets/icon-512.png`
   - feature graphic: `assets/feature-graphic-1024x500.png`
   - phone screenshots: the eight `promo-*.png` files in
     `assets/screenshots/`, in numbered order (see `listing.md`)

   Both images are drawn by `assets/draw-assets.py`, which reuses the
   launcher icon's mark. Run `python3 assets/draw-assets.py assets` to
   redraw them if the palette changes.
   The captioned screenshots are drawn by `assets/draw-screenshots.py`
   from the plain ones; run it again after retaking any of them.
4. **Testing**: internal test first, then the closed test Play may require
   (12 testers, 14 days), with the full tour - all in `TESTING.md`. Nothing
   goes to production until its checklist is done.

## Pricing

Paid, once: **$2.99 for a two-week launch, then $4.99** (DECISIONS.md, *Paid
once*). Nothing in the app changes with the price: there is no billing code.

1. **Payments profile first.** Play Console -> Setup -> Payments profile: a
   merchant account with your tax details. Play will not let a paid app be
   priced until it exists, and it can take a few days to verify.
2. **Set the launch price.** Monetize -> App pricing: $2.99 (USD), and let
   Play convert it for the other countries - or set them yourself.
3. **Put the change in your calendar** for two weeks after the production
   release goes live. On that day set the price to $4.99 the same way. It
   reaches the store within a few hours; anyone who already bought keeps the
   app. (Play's paid-app *sales* tool can't be used for this: a sale lowers a
   price, and you are raising one.)
4. **Testers and reviewers.** A paid app on a closed test may ask testers to
   buy it. Give them **promo codes** instead (Monetize -> Promo codes, up to
   500 a quarter): a code installs the app free.
5. **The listing never names the price.** Play shows it on the button, and a
   price in the description goes stale the day it changes.

## Before each release: feature freeze

From the first upload to Internal testing until production, change nothing
but fixes. Every new feature since October has changed the save format, and
each one is another thing the closed test has to prove. New features wait
for 1.0.1.

## Hosting the privacy policy

The policy is served from a small public repository of its own,
[itstrue54/fourth-and-forever](https://github.com/itstrue54/fourth-and-forever),
by GitHub Pages:

**https://itstrue54.github.io/fourth-and-forever/**

That is the URL for Play Console. The page there is `site/index.html`. To
change the policy, change `privacy-policy.md` and `site/index.html` together,
update the date, and copy `site/index.html` over `index.html` in that
repository.

## Save compatibility

`data/src/test/kotlin/com/nflsim/data/M6SaveTest.kt` loads a real save from
the first playable build and plays it on through an offseason. Keep it passing:
a release that breaks old saves breaks every dynasty in progress.

## Building from your phone (or any device)

`.github/workflows/release.yml` builds the signed bundle on GitHub, so you do
not need a particular computer.

**One-time setup**

1. On any computer with Java, create the upload key (step 1 above).
2. Base64-encode it: `base64 -w0 upload-key.jks` (Windows PowerShell:
   `[Convert]::ToBase64String([IO.File]::ReadAllBytes("upload-key.jks"))`).
3. On GitHub, Settings -> Secrets and variables -> Actions -> New repository
   secret, and add four secrets: `UPLOAD_KEYSTORE_BASE64` (the text from step
   2), `KEYSTORE_PASSWORD`, `KEY_ALIAS` (upload), `KEY_PASSWORD`.
4. Keep a second copy of `upload-key.jks` and its passwords in a password
   manager or on a USB drive. GitHub secrets cannot be read back.

**Each release**

1. Raise `versionCode` in `app/build.gradle.kts` on `main`.
2. Actions tab -> Release bundle -> Run workflow (branch: main).
3. When it finishes, open the run and download `fourth-and-forever-release-aab`.
   Upload the `.aab` to Play Console.

The workflow refuses to run from any branch but `main` and deletes the key
from the build machine when it finishes. Because this repository is public,
anyone signed in to GitHub can download a run's artifact; the bundle is signed
with the upload key but contains no secrets. Make the repository private if
you would rather not expose release builds.
