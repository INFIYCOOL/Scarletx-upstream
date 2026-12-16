# AntiGem Unified

One app built from five AntiGem editions. The base is
[pranay-shah-live/antigem-fork](https://github.com/pranay-shah-live/antigem-fork) (`vF2.0.9-beta.7`,
the newest of the five and three commits behind upstream); the Kirino and Aura NextGen features are
ported on top of it. This is the **chroot build** (`-Pchroot=true`): it drives the rooted Ubuntu
chroot and its Linux bridge.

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

## Notes

* Package name stays `antigem.ai`, so this installs over an existing AntiGem Fork build.
* Version: `2.1.0` (`version.json`, version code `2100000`).
* `termux-am` and `termux-terminal-emulator` are vendored (no submodules), so a plain clone builds.
