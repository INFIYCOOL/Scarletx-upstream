package git

import (
	"context"
	"encoding/json"
	"errors"
	"net"
	"os"
	"path/filepath"
	"strings"
	"sync/atomic"
	"testing"

	"gemini-server/pkg/models"
)

func overviewFixture(t *testing.T) (string, func(...string) string) {
	t.Helper()
	dir := t.TempDir()
	home := t.TempDir()
	for _, k := range []string{"GIT_SSH", "GIT_SSH_COMMAND", "GIT_SSH_VARIANT", "SSH_AUTH_SOCK"} {
		t.Setenv(k, "")
	}
	t.Setenv("HOME", home)
	t.Setenv("GIT_CONFIG_NOSYSTEM", "1")
	t.Setenv("GIT_ALLOW_PROTOCOL", "file")
	if err := os.Mkdir(filepath.Join(home, ".ssh"), 0700); err != nil {
		t.Fatal(err)
	}
	git := func(args ...string) string {
		t.Helper()
		out, err := runGitCmd(dir, args...)
		if err != nil {
			t.Fatal(args, err)
		}
		return strings.TrimSpace(out)
	}
	git("init", "-b", "main")
	git("config", "user.name", "test")
	git("config", "user.email", "test@example.invalid")
	git("commit", "--allow-empty", "-m", "base")
	git("remote", "add", "origin", "git@code.test:user/repo.git")
	git("update-ref", "refs/remotes/origin/main", "HEAD")
	git("symbolic-ref", "refs/remotes/origin/HEAD", "refs/remotes/origin/main")
	git("switch", "-c", "work-dev")
	git("commit", "--allow-empty", "-m", "IDE")
	git("update-ref", "refs/remotes/origin/work-dev", "HEAD")
	git("branch", "--set-upstream-to=origin/work-dev")
	git("config", "antigem.originalUrl", "https://me:secret@example.invalid/original?token=redacted")
	git("config", "antigem.mirrorUrl", "git@mirror-lan:me/project.git")
	return dir, git
}

func TestOverviewSeparatesForkFromSourceAndMirror(t *testing.T) {
	dir, git := overviewFixture(t)
	ctx := context.Background()
	base := git("rev-parse", "main")
	head := git("rev-parse", "HEAD")
	git("commit", "--allow-empty", "-m", "release notes")
	tip := git("rev-parse", "HEAD")
	refs := git("show-ref")
	var calls atomic.Int32
	read := func(_ context.Context, _, url, branch, defaultBranch string, _ *models.GitPushInfo) Site {
		calls.Add(1)
		if defaultBranch != "main" {
			t.Error("wrong base", defaultBranch)
		}
		if strings.Contains(url, "original") {
			if branch != "" {
				t.Error("private branch sent to upstream")
			}
			return Site{State: "live", Base: tip}
		}
		if branch != "work-dev" {
			t.Error("wrong branch", branch)
		}
		if strings.Contains(url, "mirror-lan") {
			return Site{State: "ssh"}
		}
		return Site{State: "live", Base: base, Active: tip}
	}
	offline, err := getOverview(ctx, dir, "", read)
	if err != nil || offline.Fork.State != "cached" || offline.Fork.Active != head || offline.Compare["active"].Ahead != 1 || calls.Load() != 0 {
		t.Fatal(offline, err)
	}
	raw, _ := json.Marshal(offline)
	if strings.Contains(string(raw), "secret") || strings.Contains(string(raw), "redacted") {
		t.Fatal("exposed credentials")
	}
	live, err := getOverview(ctx, dir, offline.Review, read)
	if err != nil || calls.Load() != 3 {
		t.Fatal(err, calls.Load())
	}
	if live.Compare["active"].State != "equal" || live.Compare["included"].State != "equal" || live.Compare["mirror"].State != "unknown" {
		t.Fatal(live.Compare)
	}
	d := live.Compare["original"]
	if d.Behind != 2 || d.Ahead != 0 || len(d.Subjects) != 2 || d.Subjects[0] != "release notes" {
		t.Fatal(d)
	}
	if refs != git("show-ref") || git("status", "--porcelain") != "" {
		t.Fatal("read changed local checkout")
	}
	git("config", "antigem.mirrorUrl", "git@different.test:repo")
	if _, err = getOverview(ctx, dir, offline.Review, read); !errors.Is(err, ErrOverviewChanged) || calls.Load() != 3 {
		t.Fatal("changed endpoint contacted")
	}
}

func TestOverviewUsesLiveDefaultWithoutConfusingPeerBranches(t *testing.T) {
	dir, git := overviewFixture(t)
	main, tip := git("rev-parse", "main"), git("rev-parse", "HEAD")
	git("branch", "trunk")
	read := func(_ context.Context, _, url, _, _ string, _ *models.GitPushInfo) Site {
		if strings.Contains(url, "mirror-lan") {
			return Site{State: "live", defaultBranch: "main", defaultTip: main, Base: main}
		}
		return Site{State: "live", defaultBranch: "trunk", defaultTip: tip, Base: main}
	}
	for _, cached := range []string{"main", ""} {
		if cached == "" {
			git("symbolic-ref", "--delete", "refs/remotes/origin/HEAD")
		}
		plan, _ := overviewPlan(dir)
		if plan.BaseBranch != cached {
			t.Fatal("wrong offline default", plan.BaseBranch)
		}
		r, err := getOverview(context.Background(), dir, plan.Review, read)
		if err != nil || r.BaseBranch != "trunk" || r.Local.Base != tip || r.Fork.Base != tip || r.Original.Base != tip {
			t.Fatal("stale default", r, err)
		}
		if !r.Mirror.BaseUnknown || r.Mirror.Base != "" || r.Compare["mirrorBase"].State != "unknown" {
			t.Fatal("peer default treated as the requested branch")
		}
	}
}

func TestOverviewReviewsTheResolvedComparisonURL(t *testing.T) {
	dir, git := overviewFixture(t)
	git("config", "antigem.originalUrl", "https://up.test/project")
	plan, _ := overviewPlan(dir)
	git("config", "url.git@new.test:org/.insteadOf", "https://up.test/")
	r, _ := overviewPlan(dir)
	if r.Original.URL != "ssh://new.test/org/project" || plan.Review == r.Review {
		t.Fatal("changed endpoint not reflected in review")
	}
	if _, err := GetOverview(context.Background(), dir, plan.Review); !errors.Is(err, ErrOverviewChanged) {
		t.Fatal("accepted review from before URL rewrite")
	}
}

func TestOverviewHandlesAmbiguousAndUnknownRefs(t *testing.T) {
	dir, git := overviewFixture(t)
	old := pushInfo(dir)
	git("config", "push.default", "upstream")
	git("config", "branch.work-dev.merge", "refs/heads/main")
	cfg := pushInfo(dir)
	if cfg.TargetBranch != "main" || cfg.Review == old.Review {
		t.Fatal("push destination not updated")
	}
	if _, err := PushReviewed(dir, old.Review); err == nil || !strings.Contains(err.Error(), "changed") {
		t.Fatal("did not stop stale push")
	}
	git("config", "remote.origin.push", "refs/heads/*:refs/heads/*")
	if pushInfo(dir).TargetBranch != "" {
		t.Fatal("wildcard refspec guessed")
	}
	git("remote", "set-url", "--add", "--push", "origin", "git@code.test:me/project")
	git("remote", "set-url", "--add", "--push", "origin", "git@code.test:copy/project")
	report, err := GetOverview(context.Background(), dir, "")
	if err != nil || report.Fork.State != "multiple" {
		t.Fatal(err, report)
	}
	if compareRefs(dir, git("rev-parse", "HEAD"), strings.Repeat("a", 40)).State != "different" {
		t.Fatal("missing history treated as synchronized")
	}
	git("checkout", "--detach", "HEAD")
	if pushInfo(dir).Review != "" {
		t.Fatal("no branch should be proposed")
	}
}

func TestAgentLinkIsExplicitScopedAndNeverSerialized(t *testing.T) {
	dir, git := overviewFixture(t)
	before := pushInfo(dir)
	if before.LinkActive || before.LinkPresent || before.AgentLink == "" {
		t.Fatal("unexpected initial link state")
	}
	sock := filepath.Join(os.Getenv("HOME"), "chosen.sock")
	ln, err := net.Listen("unix", sock)
	if err != nil {
		t.Skip(err)
	}
	defer ln.Close()
	if pushInfo(dir).LinkActive {
		t.Fatal("unlinked socket used")
	}
	link := filepath.Join(os.Getenv("HOME"), ".ssh", before.AgentLink)
	if err := os.Symlink(sock, link); err != nil {
		t.Fatal(err)
	}
	current := pushInfo(dir)
	if current.AgentSocket || !current.LinkActive || !current.LinkPresent || current.LinkSocket != sock || current.Review == before.Review {
		t.Fatal("link not detected")
	}
	raw, _ := json.Marshal(current)
	if strings.Contains(string(raw), sock) {
		t.Fatal("agent socket exposed")
	}
	git("config", "antigem.mirrorUrl", "git@new.test:repo")
	if pushInfo(dir).LinkActive {
		t.Fatal("agent carried to new destination")
	}
	git("config", "antigem.mirrorUrl", "git@mirror-lan:me/project.git")
	ln.Close()
	if info := pushInfo(dir); info.LinkActive || !info.LinkPresent {
		t.Fatal("expired agent still active")
	}
}

func TestSSHKeyRecognitionDoesNotImplyAuthentication(t *testing.T) {
	t.Setenv("HOME", "/home/test")
	s := Site{State: "ssh"}
	sshDetails(&s, "debug1: Offering public key: /home/test/.ssh/git ED25519 SHA256:abc explicit\ndebug1: Server accepts key: /home/test/.ssh/git ED25519 SHA256:abc explicit\ngit@host: Permission denied (publickey).")
	if s.State != "ssh" || s.Key != "~/.ssh/git" || !s.Recognized || s.ViaAgent {
		t.Fatal(s)
	}
	sshDetails(&s, "debug1: Offering public key: /private/path/key ED25519 SHA256:def agent")
	if s.Key != "" || s.Recognized || !s.ViaAgent {
		t.Fatal(s)
	}
}

// Exercise real Git transports against an isolated bare repository. The SSH
// stub takes no keys, rejects an unexpected socket, and never opens a network.
func TestProjectAgentUsedOnlyForApprovedOperations(t *testing.T) {
	if filepath.Separator != '/' {
		t.Skip("requires a Unix socket and shell")
	}
	dir, git := overviewFixture(t)
	home := os.Getenv("HOME")
	for _, key := range []string{"GIT_SSH", "GIT_SSH_COMMAND", "GIT_SSH_VARIANT"} {
		// The fixture uses t.Setenv, so cleanup still restores the original values.
		if err := os.Unsetenv(key); err != nil {
			t.Fatal(err)
		}
	}
	git("config", "--unset", "antigem.originalUrl")
	git("config", "--unset", "antigem.mirrorUrl")
	git("config", "ssh.variant", "ssh")
	dest := filepath.Join(home, "remote.git")
	git("init", "--bare", "-b", "main", dest)
	git("push", dest, "main", "work-dev")
	old := git("rev-parse", "HEAD")
	git("commit", "--allow-empty", "-m", "next")
	tip := git("rev-parse", "HEAD")
	sock := filepath.Join(home, "chosen.sock")
	ln, err := net.Listen("unix", sock)
	if err != nil {
		t.Skip(err)
	}
	defer ln.Close()
	bin := filepath.Join(home, ".local", "bin")
	if err := os.MkdirAll(bin, 0700); err != nil {
		t.Fatal(err)
	}
	const ssh = `#!/bin/sh
if [ "$SSH_AUTH_SOCK" != "$HOME/chosen.sock" ]; then
    echo "Permission denied (publickey)." >&2
    exit 1
fi
echo "debug1: Server accepts key: $HOME/.ssh/test ED25519 SHA256:abc explicit agent" >&2
case "$*" in
    *git-upload-pack*) exec git upload-pack "$HOME/remote.git" ;;
    *git-receive-pack*) exec git receive-pack "$HOME/remote.git" ;;
    *) exit 2 ;;
esac
`
	if err := os.WriteFile(filepath.Join(bin, "ssh"), []byte(ssh), 0700); err != nil {
		t.Fatal(err)
	}
	t.Setenv("PATH", bin+":"+os.Getenv("PATH"))
	t.Setenv("GIT_ALLOW_PROTOCOL", "ssh")
	before := pushInfo(dir)
	if err := os.Symlink(sock, filepath.Join(home, ".ssh", before.AgentLink)); err != nil {
		t.Fatal(err)
	}
	ctx := context.Background()
	offline, err := GetOverview(ctx, dir, "")
	if err != nil || !offline.Push.LinkActive {
		t.Fatal(offline, err)
	}
	live, err := GetOverview(ctx, dir, offline.Review)
	if err != nil || live.Fork.Active != old || live.Fork.State != "live" || !live.Fork.ViaAgent || !live.Fork.Recognized {
		t.Fatal(live, err)
	}
	if _, err = PushReviewed(dir, ""); err == nil || !strings.Contains(err.Error(), "publickey") {
		t.Fatal("unreviewed push received the agent", err)
	}
	if git("--git-dir="+dest, "rev-parse", "work-dev") != old {
		t.Fatal("unexpected write")
	}
	if _, err = PushReviewed(dir, live.Push.Review); err != nil {
		t.Fatal(err)
	}
	if git("--git-dir="+dest, "rev-parse", "work-dev") != tip {
		t.Fatal("approved push missing")
	}
	if os.Getenv("SSH_AUTH_SOCK") != "" {
		t.Fatal("agent leaked to bridge environment")
	}
}
