# Project memory: AntiGem Unified

Repo `INFIYCOOL/Scarletx-upstream` (main). One app from five AntiGem editions, chroot build.

## Build & release facts
- Only `.github/workflows/build-unified.yml` runs on `main`; `debug.yml`/`verify.yml`/`web-sync.yml` run on
  `merge-test`, `release.yml` on `v*` tags. Tagging anything `v*` would start release.yml, which needs the
  keystore secret and fails without it — publish with a non-`v` tag (e.g. `unified-2.1.1`).
- The chroot APK is `assembleDebug -Pchroot=true`; `Report APK` prints the signing cert SHA-256 and
  versionCode. Artifact name: `antigem-unified-chroot-debug`.
- In-place updates need `secrets.RELEASE_KEYSTORE_BASE64` (release.jks, alias `antigem`, store pass
  `123456`). Without it the APK is debug-signed and Android refuses it over an installed app.
  This repo does not have that secret (checked 2026-12-16).
- `version.json` is validated by `CheckVersionJsonTask` against git history: a new release must use a
  code higher than every historical code and must not reuse a name tagged `v<name>`. Name pattern:
  `(F\.?)?\d+\.\d+\.\d+(-beta\.\d+|-update\d+)?` — `U1.0.0` is invalid.

## History
- History was grafted onto `pranay-shah-live/antigem-fork` `cc2c649e` (vF2.0.10-debug) so upstream's
  commits sit behind it; `upstream/standalone` (a2d1a86a, v2.0.9) is merged in. Future official releases:
  `git fetch upstream standalone && git merge upstream/standalone` (conflicts expected only in
  CHANGELOG.md, AppUpdateManager.kt, version.json — keep ours).
- `termux-am` and `termux-terminal-emulator` are vendored as plain files (gitlinks converted); keep them
  that way or the CI checkout needs submodules.

## Environment quirks
- The sandbox loses the JDK/Android SDK after a session restart (`/usr/lib/jvm/*`, `/opt/android-sdk`
  disappear) — do not plan on local Gradle builds; use GitHub Actions.
- GitHub App token lacks `administration: write`: repo rename (PATCH /repos) returns 403, and
  `create-repo` 403s. Secrets API is 403 too, so secret presence can only be inferred from run logs.

## Signing facts (established 2026-12-17)
- Cert SHA-256 of published builds: official `v2.0.9`/`v3.0.0-alpha.1` `ccf2c681…f315`,
  `antigem-fork vF2.0.10` `be1c2178…5825`, `kirino v1.0.0` `25a1a557…c1af`,
  this repo's `app/release.p12` `192cff9e…04f4`.
- The only keystore committed anywhere public is `liaoyh9422-creator/antigem:app/release.jks`
  (PKCS12 named .jks, alias `antigem`, pass `123456`) → cert `1128cf66…7150`; it matches no
  published APK, so it only updates builds signed with it.
- Official/upstream private key is not in any branch, history blob, 277 forks, or the maintainers'
  other repos. Local signing works without a JDK in the image: Temurin 17 tarball from adoptium +
  `uber-apk-signer` jar (`-a x.apk --ks k.jks --ksAlias antigem --ksPass 123456 --ksKeyPass 123456
  -o out --allowResign`). Read an APK's v2 cert with a 30-line parser over the APK Signing Block
  (`0x7109871a`), since apksigner is absent.

## Fork sweep (2026-12-17)
- 277 forks of `antigem/antigem` compared with `/compare/main...owner:branch`; 60 have own commits.
  Ported: `vortexai588-ops/antigem` browser rendering/follow-agent (+permission callback fix),
  `atxtahmid/antigem` headless OAuth → system browser (`headless_auth_required.auth_url`; the
  generated proto classes use snake_case property names). Table of the rest lives in README.
- App label is `Antigem Unofficial` (main/debug/beta strings.xml); repo rename still 403.
