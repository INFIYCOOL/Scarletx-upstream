package ai.antigem.data.edition

/** How much of an edition's own work this app carries. */
enum class EditionStatus { MERGED, PARTIAL, SUPERSEDED }

/** One of the forks this app was combined from. */
data class Edition(
    val id: String,
    val name: String,
    val repo: String,
    /** The upstream state the edition was built on, as the edition itself reports it. */
    val basedOn: String,
    val summary: String,
    val brings: List<String>,
    val status: EditionStatus,
    /** What of this edition is missing, and why. */
    val note: String? = null,
)

/**
 * The five repositories this app combines. AntiGem Fork is the base (it tracked upstream the
 * closest); Kirino and Aura NextGen contribute the features ported on top of it; the two v1.2.1
 * forks are byte-identical snapshots whose only own work is the backup options.
 */
object Editions {
    val all = listOf(
        Edition(
            id = "fork",
            name = "AntiGem Fork",
            repo = "pranay-shah-live/antigem-fork",
            basedOn = "vF2.0.9-beta.7 · 2026-12-16",
            summary = "The base of this app: the newest edition, three commits behind upstream.",
            brings = listOf(
                "Web Sync: steer the phone's chats from a desktop browser",
                "JEV system-1 router that sends simple turns to a cheap path",
                "Android automation over ADB, Shizuku or root",
                "Jarvis MCP, voice calls and the message queue",
                "Teams, custom package name, text selection in messages",
            ),
            status = EditionStatus.MERGED,
        ),
        Edition(
            id = "kirino",
            name = "Kirino",
            repo = "Megu-Xm1kah/kirino-moe",
            basedOn = "2026-12-08 upstream · 413 commits ahead",
            summary = "Cloud desktops and a cloud file manager, on a slimmed-down rebuild.",
            brings = listOf(
                "Cloud Desktop: noVNC viewer for an InstaBox or Colab machine",
                "Colab runtime picker (CPU, GPU, TPU, High-RAM) with tunnel repair",
                "Desktop quick keys, trackpad and resolution presets",
            ),
            status = EditionStatus.PARTIAL,
            note = "The InstaBox file manager and dsh-bridge daemon are not merged: they need Kirino's " +
                "own Go bridge and its reworked Files screen, which replaces this app's file browser.",
        ),
        Edition(
            id = "aura",
            name = "Aura NextGen",
            repo = "Akash420421/Aura-NextGen-2",
            basedOn = "2026-11-11 upstream · 135 commits ahead",
            summary = "A voice-first rebuild with an automation kernel and bundled agent skills.",
            brings = listOf(
                "Gravitas skill: engineering discipline for every agent",
                "last30days skill: recent-posts research over public sources",
            ),
            status = EditionStatus.PARTIAL,
            note = "The Aura live-voice engine, phone-control kernel and its chat UI are not merged: they " +
                "are built on Aura's own chat pipeline (agent event bus, context bridge, memory V2) and " +
                "would replace this app's chat instead of extending it.",
        ),
        Edition(
            id = "legacy",
            name = "AntiGem 1.2.1",
            repo = "Ms-web-cyber/antigem · Moclapz/antigem",
            basedOn = "v1.2.1 · 2026-11-19",
            summary = "Two byte-identical snapshots of upstream 1.2.1.",
            brings = listOf(
                "Backup with the Linux environment and SSH keys",
                "Migration notice pointing at ai.antigem",
            ),
            status = EditionStatus.SUPERSEDED,
            note = "Carried by the base already; the snapshots add no code of their own.",
        ),
    )

    val mergedCount: Int get() = all.count { it.status == EditionStatus.MERGED }
}
