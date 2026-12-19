# AntiGem Dev

Changes on `standalone` and `standalone-dev`, including the former Canary branch, grouped by upstream version.
See [CHANGELOG.md](CHANGELOG.md) for upstream changes.

Edit `scripts/changelog_dev.json` and run `python3 scripts/changelog_dev.py` to regenerate this file.

## 2.0.9

- Merge AntiGem 2.0.9 Final (stable, version code 169) from standalone including its published changelog and upstream version feed. Keep the Canary package, the native Droidspaces engine, both terminal paths, Quick Commands, IDE and build tooling on the v2 codebase.
- Bundle 63 additional German translations for message queues, OpenCode accounts, Teams and terminal settings. Preserve Canary's 1,577 existing strings and English fallback. Pin the verified language index in the Canary Gitea build.
- Document all 13 upstream branches, the separate Alpha package, shared chroot bridge paths and the 2.0.9 Canary update checks. Record the APK checksum and the remaining on-device test.
- Plan per-container bridge checks and repository installs, followed by one target-specific package manager for Linux, Android, development tools and containers.
- Test the APK's Linux bridge through a private pipe in a selected running guest. Check the process ID, user, workspace, binary digest, reply and version without switching the IDE or exposing a port.
- Create named Droidspaces guests from the official ARM64 catalog, the Linux Containers mirror and custom HTTPS repositories. Filter and search images, verify sizes and SHA-256 twice, and validate Ubuntu or Debian before publishing each stopped guest.
- Keep guest start, project access, terminal, password setup and build-environment inspection tied to the selected container. Preserve the existing Ubuntu installation and remove the default passwordless Incus rule from newly imported Ubuntu images.
- Group Linux, development, Android and Docker packages under Manage for each installation. Reuse the active chroot's Android setup and tool checks from Android Development while keeping the Termux path available.
- Show the exact package list and target before installation. Run guest APT as the verified user with an interactive sudo prompt in a private terminal, keeping the Android toolchain installer disabled for guests until the full IDE connection is available.
- Keep a full-height touch target on the chroot package entry. Use one fresh sudo session for the APT refresh and install in the same private guest terminal.
- Calculate archive limits and copy blocks with BusyBox awk on Android so the 2 GiB bound cannot overflow mksh's signed 32-bit arithmetic. Test exact and oversized boundaries.
- Pin the indexed German catalog, container and Linux package translations for Canary builds on Gitea.
- Prefer the selected Droidspaces terminal when opening another shell and keep automatically detected build diagnostics on the same guest across refreshes.
- Document the two standard repositories, optional sources, guest-specific package workflow, concurrent device test, and the read-only comparison of both boot modules. Leave boot behavior and SELinux rules unchanged.
- Plan a private, authenticated guest IDE session with independent tabs and a verified transition to standalone and standalone-dev.
- Serve the existing project, editor, file and Git endpoints over a private multiplexed Droidspaces pipe. Authenticate every request with a fresh in-memory key and exclude hub, shell, MCP and shutdown routes.
- Carry concurrent IDE calls over one process-bound OkHttp connection. Stream the verified Linux binary as the guest account, send credentials only through its pipe, and disable network proxies, redirects and automatic replay.
- Connect a managed Ubuntu guest to a separate IDE workspace with its own tabs, project picker, search, images, Git and project terminal. Preserve edits on disconnect, require explicit discard and keep chroot-only run actions out of guest mode.
- Ship the pinned ARM64 Droidspaces engine, IDE translations and APK checks on standalone and standalone-dev in the manual Gitea workflow. Preserve independent app and language branches in offline backups and restores.
- Show the guest name and active file in the page overview, pause IDE polling offline, and test tab isolation plus shell quoting for project paths.
- Document how to connect, test and leave the guest IDE, the remaining agent and build scope, and the 2.0.9 ARM64 APK checks with a disposable Ubuntu guest on the phone.
- Plan a single verified working environment for the editor, Files, new terminals and project runs. Keep system services and existing sessions pinned.
- Stage guest Run commands over the authenticated IDE pipe in a private, expiring file. Keep script contents and environment variables out of Android process arguments and remove pending files on disconnect.
- Choose a verified Droidspaces container as the work environment for the IDE, Files, Run and new terminal tabs. Switching is explicit and lasts until disconnect or app restart. Open terminals and chats keep their original system.
- Read and write through the guest file service with separate favourites, history, file selections and cached exports. The shared projects directory remains writable from both Ubuntu systems.
- Use guest project and global Run profiles, suggestions, build checks, Git choices and PTYs. Check the original session before restarting jobs and refuse stale or offline targets.
- Start installed Codex, Claude, OpenCode, agy or dsh commands from the guest IDE in a project terminal without copying credentials or chat history. Added English and German work environment labels.
- Document how to verify the shared ~/projects mount, check PATH entries, distinguish guest and chroot tools, start agents in the IDE and return to the previous work environment.
- Pin Gitea builds to language revision bfc738d. Both English and German copies were fetched by commit and compared with the development build inputs.
- Add a guide to where Codex runs and record the ARM64 Workspace APK checks, isolated guest Run and file tests, terminal interruption, reconnect and cleanup.
- Plan direct per-tab destinations in the terminal menu and drawer, independent of the active IDE workspace, before the guest SDK installer and chat integration.
- Choose the destination of each new terminal tab in the floating menu or side drawer. Keep AntiGem Ubuntu, the active Droidspaces guest, configured Termux and SSH accessible together. A star identifies the workspace. A one-off shell never changes IDE, Files, Run or chat routing.
- Bind local tabs to the selected installation and account, reject stale targets, keep shortcuts tied to their originating shell and suppress Git choices from an unrelated environment.
- Open workspace management in the terminal and reconnect or disconnect with the existing unsaved-edit warning. Updated English and German wording and added tests for both Ubuntu selections, multiple guests, Termux availability and SSH.
- Pin Gitea builds to the matching English and German terminal menu strings from antigem_languages (324ecb6).
- Document how to open a different Ubuntu per tab, keep Codex in its launch environment, check shared files and disconnect a guest workspace from the terminal.
- Record how the upcoming guest installer must keep package selection, checks and installation bound to one guest when the user opens a different terminal.
- Record the signed 2.0.9 Sessions APK, automated checks, and the isolated English and German device preview with simulated destinations.
- Plan a shared workspace overview that distinguishes the phone default from an active guest and individual terminal tabs.
- Show AntiGem Ubuntu installations and Droidspaces containers together in Manage workspace. Distinguish the phone default and active guest, and reuse each system’s management, setup and package screens.
- Register systems added from the terminal before switching. Confirm the target and app restart, recheck the account and manifest, and protect open IDE changes and active guest or remote connections.
- Bind management terminals to the selected local installation and avoid opening another system if it disappears. Cover workspace selection and stale targets with five new unit tests.
- Point Gitea at antigem_languages e675c4d for the shared workspace manager and switch confirmation in English and German.
- Add a workspace preview to the isolated UI test app for checking two Ubuntu installations, active and stopped containers, and unsaved editor changes with simulated actions.
- Explain Use this, the local default, the active workspace, per-tab choices and how a second Ubuntu affects existing guest project shares.
- Document a read-only comparison of the Ubuntu 26.04 chroot and the running Ubuntu 24.04 guest with the bundled build environment inspector.
- Record the signed Workspaces APK, the isolated confirmation and navigation checks, and read-only checks of the guest project shares and tool inventory.
- Add 20 Codex CLI templates and 33 separate Codex Chat shortcuts with searchable descriptions, insertion or copy only for chat, and a one-time migration that preserves custom aliases, order and deletions.
- Bind Android Development, the guest package manager and IDE build review to the selected Ubuntu guest. Use a fresh guest inventory for the version picker, dependency checks, storage estimate and license review.
- Stage the bundled setup scripts with a verified archive, guest PID and account checks, an interactive private sudo terminal and an installation lock. Recheck requested tools as the guest user on return.
- Add a read-only guest setup fixture and regression tests for guest identity, stale selections, consent, storage and archive handling.
- Pin the verified English and German guest tools and Codex shortcut translations for Gitea builds.
- Keep per-guest dialog state in a separate Compose function for Android DEX compatibility and keep the private setup terminal awake during installation.
- Separate the /copy explanation from the IDE clipboard hint in both languages and identify new guests with no managed build tools.
- Document Ubuntu guest tool setup, active versus local settings, both Codex menus, verified APK and on-device tests, including the remaining Android SDK license and framework build checks.
- Bind Android tool setup to the managed Debian or Ubuntu account and OS version. Check LLVM packages from the target APT index before offering ARM64 NDK versions.
- Add a separate, verified Android setup path for other registered Ubuntu chroots without switching the default or borrowing the active IDE project.
- Replace the Android Development settings entry with Packages and tools. Choose a registered AntiGem system or managed Droidspaces guest, confirm a stopped guest's start and review packages without changing the workspace.
- Move APT, build versions, REA setup and ADB installation or repair into the package centre. Keep connection settings and container management separate and point build diagnostics to the shared entry.
- Bundle android-dev 1.2.8 and update the Gitea pins for the new package screen, target-aware setup messages, and the English and German language files.
- Keep the selected installation visible in setup and confirmation. Preserve the Termux and server ADB installers, separate local ADB repair from pairing, and describe system CMake, APT and storage correctly on Debian.
- Translate the remaining German package groups, progress and ADB controls. Test the real shell probe with empty package lists, incomplete LLVM sets and Java runtimes without a compiler.
- Update the installation guides with the new settings path, Debian prerequisites and the distinction between an installation destination and the current workspace.
- Document the verified package centre APK, the disposable Debian 13 installation and the separate screen checks for multiple SDK platforms, NDK selection and APT review.
- Add managed Droidspaces options with offline hostname, DNS, supported RAM limits and read-only Android folder selection. Preserve the shared projects mapping and show actual guest access, resource usage and processes.
- Create, verify, restore and delete a private sparse image backup per stopped container. Check the guest, source, image and revision again before replacing files. Keep shared projects and container settings outside the backup.
- Show open guest terminals before Stop or Restart, require disconnecting the guest IDE and lock managed starts during image operations. Include English and German options and a separate UI test fixture.
- Size the container dialog to its content, show physical usage next to the image limit and reject invalid pasted settings. Recheck the PID after restart and report a backup lock separately from engine deployment.

## 2.0.9-beta.7

- Integrated the upstream Beta 7 fixes and reconciled the local and GitHub development histories. The fork now keeps its own changelog, including its Beta 4 to Beta 6 notes.
- Rename saved variables and update matching command placeholders in their scope in a single save. The editor previews the number of affected templates and checks for duplicate names.
- Search variables by name or description in the command editor. Hold a row or tap its info icon to read the description and current value. Built-in prompts include examples in English and German.
- Added 121 templates for Git, Gitea, SSH, files, Linux, Android, Docker and QNAP. Existing shortcuts and previously removed examples keep their state when the menu is upgraded.
- Add configurable ten-character Android package names and isolated signing settings for ARM fork builds. Keep the companion, Termux commands, German pack and setup assets aligned with the selected variant.
- Add a manual Gitea Actions workflow for ARM64 Debug, Release or both with the Ubuntu bridge, pinned translations, setup scripts and X11. The default check verifies the runner and scripts without signing or publishing.
- Check each APK, X11 companion and command package together. Upload only matching files and SHA-256 checksums to a draft before publishing a versioned Gitea prerelease for the selected commit.
- Add a full runner verification mode that builds both variants with separate temporary keys, validates the paired APKs and discards the results without creating a release.
- Document how to select a command variable, review changes before renaming, check the working directory and choose a Git or SSH destination. Include Gitea setup, package IDs, signing, verification and recovery instructions.
- Raise the in-process Kotlin heap limit to 10 GiB for cold Gitea app builds after a 4 GiB out-of-memory failure. Limit the JVM to four logical processors and keep local and X11 build settings unchanged.
- Document the Beta 7 update checks, Git and variable examples and local menu timings. The targeted suite passed 88 Android unit tests, 217 bridge tests and six Python tests. All 141 templates passed shell syntax checks, including 53 Git commands also exercised in isolated test repositories.
- Follow the manifest resource ID to verify the X11 shortcut target in optimized Release APKs. Cover shortened resource paths, missing entries and multiple configurations in two additional tests. Record the verified Beta 7 APK checksum and signing checks.
- Ignore PKCS12 key files in Git. Explain Gitea’s empty secret fields, key aliases and certificate names, how to verify the Base64 copy, and which signing key to keep for Dev and X11 updates.
- Add English and German labels for sorting, Bash shortcuts and optional variable defaults. Pin the verified languages-dev pack for Gitea builds.
- Open Quick Commands from fresh interactive Bash tabs with /q, /git, /qnap and the other built-in categories. Search by command, title or description, or use /q @Name for a custom category. The terminal and IDE console require explicit insertion and Enter.
- Choose which variable values to keep when copying, inserting or running a reviewed command. Preserve descriptions and folder overrides. Values are single-use by default.
- Reorder categories, commands, favorites and variables with drag handles, one-step arrows or alphabetical sorting in either direction. Save only visible positions, keep history chronological and retain the order in JSON and XML.
- Document the shortcuts, search filters, shared order and variable scopes. Test repeated requests through the bundled terminal parser, scoped changes, stale selections and both archive formats.
- Make the German /q Speicherplatz example match all four storage templates. Update the Gitea language pin and document the Beta 7 Slash APK checks, including folder and history isolation, Bash integration and sorting.
- Add English and German shortcut editor labels, Bash execution warnings and import guidance. Pin the updated German language pack in Gitea builds.
- Correct the Ubuntu login hand-off for systemd profiles that initialize PROMPT_COMMAND as a Bash array. Verify the launch with an isolated home and the original Ubuntu profile scripts. Keep the user's shell startup files intact.
- Set the global search shortcut in the quick menu settings and assign editable shortcuts to built-in and custom categories. Suggest a short name for new categories, validate names across the collection and show shortcuts beside entries.
- Add optional command aliases such as /ssh_nas. By default an alias opens review. A user can opt a fixed global one-line command into execution in a new Bash tab. Folder commands and variable templates stay in review. JSON and XML retain shortcuts and reset execution permissions on import.
- Keep the dragged row under the same finger across direction changes. Animate the gap, scroll at the edges and change the draft list only on release. Add regression tests and German instructions for the Aliases APK.
- Let users turn direct Bash execution on or off for one fixed global alias in the terminal preview. Save the choice immediately for new tabs without sending input to the current shell. Explain ineligible commands, update English and German, and test opt-in, revocation and stale previews.
- Document the AliasCheck APK verification and a Droidspaces 7.5.0 feasibility test. Compare the existing chroot with systemd in a container, cover networking and permissions, explain the catalog TLS error and outline a terminal-first integration. No runtime switch is included.
- Isolate Canary development and translations on antigem-canary, add English and German Droidspaces terminal labels and support offline backup and restore of both development branch pairs.
- In Canary, open the Droidspaces picker from both terminal session menus. Show running and stopped containers, check PID 1, network, container type and Linux accounts, and start only on request using the saved configuration. Add English and German status messages for newer and older backends.
- In Canary, open a separate terminal as the selected regular user after checking the container PID and account. Keep the IDE, agents and chroot on their previous runtime. Use global Bash shortcuts in preview mode without sending command templates or stored values to the guest.
- Cover the Droidspaces 7.5 and 7.6 status formats, stopped containers, explicit startup, stale sessions, guest identity checks, quoting and shortcut privacy in terminal unit tests.
- Document how to open a Canary terminal, why Droidspaces 7.5 and 7.6 report different fields, how the Network Interceptor affected the catalog, and which guest checks remain. Explain matching Canary backups and how to inspect upstream branches without merging them.
- Match Droidspaces dev’s 255-byte container name limit, test the boundary alongside a second guest and mirror the picker’s navigation icons for right-to-left layouts.
- Record the two-branch Droidspaces update, the Canary APK checksum, 107 Android unit tests, 217 Go tests and 14 Python tests. Verify the app and X11 signatures, both IDE bridges, language packs, packaged classes, read-only device inventory and simulated interactive login. Include the remaining on-device steps.
- Canary builds can package a pinned ARM64 Droidspaces 7.6.0 engine from dev and its matching BusyBox, with dedicated data, daemon, mount, control group and NAT names. AntiGem uses its own binaries and leaves host SELinux enforcement unchanged.
- The terminal now offers explicit engine installation, device and Ubuntu projects folder checks, and a separately confirmed AntiGem boot module. It never starts containers at boot. Reserve this storage from chroot installs and provide English and German prompts.
- Add Gitea check and verify jobs for the Canary branch, build the matching ARM64 tools from pinned sources and check both APK variants without using publication keys. Document the nine implementation steps and the full Ubuntu ~/projects share.
- Use shared runtime identities for the local bridge, project sessions, IDE profiles, Run and Android tooling. Preserve the existing Termux, Ubuntu and remote keys. Recheck the exact selected Ubuntu before attaching a prepared project terminal.
- Add explicit Ubuntu 24.04 Minimal ARM64 setup from a pinned, size-checked and SHA-256 verified official image. Prepare a stopped unprivileged systemd guest with NAT, a regular user and disabled SSH, in an ext4 sparse image or directory.
- Share the entire selected Ubuntu ~/projects with owner mapping and request read-only Android storage. Add a guest write-and-cleanup test, guarded stop and a searchable settings entry. Refuse mismatched source folders without changing project ownership.
- Check for a mounted cgroup v2 hierarchy and give mapped guest root just the directory traversal needed to start a folder-backed guest. Never change permissions on the source Ubuntu or its projects.
- Keep unprivileged NAT as the default. Offer a separately labelled privileged Ubuntu installation only on compatible Android IDs and verify the saved mode before starting. Never select it automatically.
- Fix Ubuntu account creation in the extraction jail. Invoke test and echo through the bundled BusyBox even when PATH has no tools, and use Android sh for the host-side helpers.
- Separate the Ubuntu chroot and Droidspaces in Build environment. Default to the selected terminal, check the guest PID and login, and stream the packaged inspection script to the running system without starting it or changing the IDE or build destination.
- Read the shell independently of IDE project files. Show separate errors for stopped systems, permission problems, timeouts and incomplete results. Point build-tools warnings at the failing binary, including zipalign.
- Show the install and update destination in Codex settings. Include English and German environment labels and a read-only guest view.
- Test shell inventory with a clean guest, a stopped guest, a changed account or PID, long scripts, and a mismatched zipalign alongside a working aapt2.
- Keep the original Ubuntu runtime visible beside changing chat titles in the terminal switcher. Label the new-session command with its destination.
- Restore Bash job control in new Droidspaces tabs when the guest user switch leaves the shell without a controlling terminal. Keep the existing login when a terminal is attached.
- Document the verified Canary APK, guest job-control test and separate Ubuntu inventories. Track Droidspaces repositories and per-container settings in the integration plan.
- Add English and German labels for direct guest terminals, container management and optional password setup. Use the updated Canary language pack in Gitea builds.
- Open the running Ubuntu guest directly from either terminal switcher. Reuse its verified destination, recheck the PID and verify the actual login in the new PTY. Return to management when the choice is unclear.
- Show a separate Droidspaces card with live container state, direct management and shell access below the local runtime in Where agents run. Keep the current IDE and agent destination unchanged.
- Offer password-based sudo for the managed Ubuntu account. Confirm the change, run passwd in a private guest terminal, and grant group membership only after a successful password change. Keep the guest root password locked.
- Document how to open a guest shell and configure sudo on an existing installation. Record the device measurements, cancellation tests and remaining manual checks.

## 2.0.9-beta.6

- Tap the lightning button next to the terminal tabs to search commands by category. Hold it for favorites. Larger touch targets are available in the menu settings.
- Hold a command to preview its template or hold its icon or description to edit it. Check variables and local Git suggestions before copying or inserting a line. The terminal waits for Enter.
- Back up the command menu in JSON or XML. Exporting saved variable values is optional. Importing shows a summary and asks before replacing the collection.
- The IDE's Git overview shows the push destination and compares the active and default branches across the local project, fork, original and mirror. Switching projects in the overview leaves the editor open.
- Server checks require confirmation. SSH diagnostics distinguish a recognized public key from a successful read. You can connect a terminal agent per project for checks and confirmed pushes.
- Added separate fork notes to this changelog, including earlier changes based on Beta 4 and Beta 5.

## 2.0.9-beta.5

- Added an IDE start page, a navigation bar, a collapsible project terminal and project search that includes unsaved edits.
- Shared editable command shortcuts and variables across Terminal, Run and the IDE. Git push confirmation now shows the destination and the bridge's SSH environment.
- Focused Android tool selection and progress on the requested packages. Build environment can preview and save shell defaults for the current user.
- Fixed Codex marketplace installation requests to use the remote plugin ID.
- Added an optional German language pack, an isolated UI test app and backups for the plugin and language repositories.

## 2.0.9-beta.4

- Added build environment checks, Android tool version selection and project-specific SDK, NDK and CMake detection. Improved native build tool checks on ARM64.
- Shared run profiles across project views. Added navigation from compiler errors, project symbol search and suggestions for open files.
- Fixed shared folder detection in chroot and avoided changing shell preferences or temporary directory permissions during inspection.
- Paired AntiGem Dev with its own X11 companion. Desktop setup now copies keyboard data through the Ubuntu XKB directory link.
- Added offline source backups for the Dev app, tool plugins and X11 dependencies. Excluded private screenshots.
