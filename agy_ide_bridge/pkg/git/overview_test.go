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
