# Antigem Unofficial

One app built from five AntiGem editions. The base is
[pranay-shah-live/antigem-fork](https://github.com/pranay-shah-live/antigem-fork) at `vF2.0.10-debug`,
with the latest official AntiGem (`antigem/antigem` `standalone`, `v2.0.9`) merged into it, so the
fork's own work and everything upstream shipped are both here. The Kirino and Aura NextGen features
are ported on top of that. This is the **chroot build** (`-Pchroot=true`): it drives the rooted
Ubuntu chroot and its Linux bridge.

## The five editions

| Repository | Role in this build | Status |
| --- | --- | --- |
| [pranay-shah-live/antigem-fork](https://github.com/pranay-shah-live/antigem-fork) | The base: Web Sync, JEV router, Android automation, Jarvis, message queue, Teams | Merged (is the base) |
| [Megu-Xm1kah/kirino-moe](https://github.com/Megu-Xm1kah/kirino-moe) | Cloud Desktop: InstaBox and Colab noVNC viewer | Ported |
| [Akash420421/Aura-NextGen-2](https://github.com/Akash420421/Aura-NextGen-2) | Bundled agent skills: `gravitas`, `last30days` | Ported |
| [Ms-web-cyber/antigem](https://github.com/Ms-web-cyber/antigem) | v1.2.1 snapshot, byte-identical to the next row | In base |
| [Moclapz/antigem](https://github.com/Moclapz/antigem) | v1.2.1 snapshot | In base |

## What this build adds

**Cloud Desktop (from Kirino).** Settings → Editions → *Open Cloud Desktop*. A noVNC viewer for a
cloud machine (InstaBox private key, or a Colab runtime with a CPU/GPU/TPU picker), in its own task
and its own `:clouddesktop` process. Quick keys, trackpad, resolution presets and the viewer's own
ticket server are included; the noVNC bundle ships in `app/src/main/assets/cloud`.

**Aura skills (from Aura NextGen).** `gravitas` (an engineering reliability runtime) and
`last30days` (recent-posts research) ship in `app/src/main/assets/edition-skills`. Settings →
Editions → *Install for every agent* writes them, through the IDE bridge, into each agent's own
skills folder (`~/.claude/skills`, `~/.gemini/antigravity/skills`, `~/.config/opencode/skills`,
`~/.codex/skills`, `~/.dsh/skills`).

**Settings → Editions.** A page that names every source repository, what it brought, and what could
not be merged, so the provenance of each feature is visible in the app.

## Every fork, checked

All 277 public forks of `antigem/antigem` were compared against upstream (`main`): 60 carry commits of
their own. The ones that add something this build did not have, and what came of them:

| Fork | Ahead | Taken |
|---|---|---|
| `vortexai588-ops/antigem` | 6 | browser: an agent's page keeps rendering behind the chat, the browser follows the agent into the tab it opens, camera/microphone prompt callback fixed |
| `atxtahmid/antigem` | 28 | sign-in: a headless OAuth URL opens in the system browser |
| `giorgibwork/antigem` | 51 | not yet: animation polish across reasoning steps, step pills and the effort sheet |
| `hunterex2216/antigem` | 13 | not yet: SmartRoutines, VoiceBiometrics, PrivateVault, Touch gestures |
| `tadak5422-spec/Dui-Ai-King` | 47 | not yet: network, updater, credential and permission hardening |
| `Pradip-Rana-9/antigem`, `KrishnGupta1/antigem-K`, `Zockim/antigem-vid-o-` | 10 | not yet: `PluginUpdateCheckWorker`, repository install progress |
| `galaxy5160/antigem` | 6 | not yet: Cline OAuth login in the bridge |
| `743553649/agy-and-claude` | 82 | not yet: Simplified Chinese translation and docs |
| `hebimind-boop/antigem` (LimitX), `Chandan8952/antigem`, `rykeyjohnson-creator/antigem` (Aisha), `exeHorizon423/TealForge`, `mdshahiid09-bit/kestrel`, `Danish797035/DCAT`, `asrzzzz/antigem` | 5-25 | not yet: each is a full rebrand or a rewrite of one screen (launcher icon, sidebar, studio), not a patch |

The rest of the 60 are CI workflows, version bumps and rebrands that carry no feature.

## What was not merged, and why

* **Aura's live-voice engine, phone-control kernel and chat UI.** They are built on Aura's own chat
  pipeline (agent event bus, context bridge, memory V2) and would replace this app's chat instead of
  extending it. Porting them is a rewrite of the chat layer, not a merge.
* **Kirino's InstaBox file manager and dsh-bridge daemon.** They need Kirino's own Go bridge and its
  reworked Files screen, which replaces this app's file browser.
* **The v1.2.1 snapshots.** Nothing unique beyond the backup options the base already has.

## Build

The chroot APK is built by GitHub Actions (`.github/workflows/build-unified.yml`) on every push to
`main`, and uploaded as the `antigem-unified-chroot-debug` artifact:

```bash
./gradlew assembleDebug -Pchroot=true
```

Locally the same build needs JDK 21, the Android SDK (compileSdk 37.1, NDK 27.1.12297006), Go (for
the IDE bridge) and Node 22 (for the Web Sync UI bundle):

```bash
npm --prefix web-sync-ui ci && npm --prefix web-sync-ui run build
./gradlew assembleDebug -Pchroot=true
```

The APK lands in `app/build/outputs/apk/debug/`.

## Installing it over your current AntiGem

Android only replaces an installed app when the new APK carries the same signing key. This workflow
signs with `RELEASE_KEYSTORE_BASE64` whenever that repository secret exists (the same keystore
`debug.yml` uses), and every run prints the signing certificate's SHA-256 and the APK's
`versionCode` in the *Report APK* step. The build here is `2.1.3` (`2100300`), above every released
code, so the version check never blocks the install.

1. Add the AntiGem release keystore (`release.jks`, alias `antigem`, store password `123456`) as the
   secret `RELEASE_KEYSTORE_BASE64` — `base64 -w0 release.jks` — then run *Build Unified (chroot)*.
2. Compare the digest the run prints with the one your installed app was signed with:
   `adb shell dumpsys package antigem.ai | grep -i -A2 signatures`, or
   `apksigner verify --print-certs` on the APK you installed.
3. Same digest: `adb install -r antiGem-chroot-debug.apk` updates in place and keeps your data,
   settings and chroot. The artifact is under the run's *Artifacts* section.
4. No keystore, different digest: either re-sign the built APK with the key you installed with
   (`apksigner sign --ks your.jks --ks-key-alias <alias> --out updated.apk antiGem-chroot-debug.apk`),
   or keep your data across a reinstall with `adb uninstall -k antigem.ai` before installing. A plain
   uninstall wipes app data, and with it the chroot.

Without the secret, release builds are signed with the repository's own key, `app/release.p12`
(alias `antigem`, password `123456`). Every APK this workflow publishes then updates over the previous
one, so a single uninstall is enough to move onto this fork; the key is public, like the code, and only
signs builds of this fork. Adding the official `RELEASE_KEYSTORE_BASE64` secret overrides it and makes
even that first install a plain update.

## Notes

* Package name stays `antigem.ai`, so this installs over an existing AntiGem Fork build.
* Version: `2.1.1` (`version.json`, version code `2100100`).
* `termux-am` and `termux-terminal-emulator` are vendored (no submodules), so a plain clone builds.
* History is the fork's own, with upstream's commits behind it, so the next official release merges
  with `git fetch upstream standalone && git merge upstream/standalone`.
