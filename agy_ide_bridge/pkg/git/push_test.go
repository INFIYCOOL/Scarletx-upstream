package git

import (
	"os"
	"path/filepath"
	"testing"
)

func TestPushLabelOmitsCredentialsAndQueries(t *testing.T) {
	for _, c := range []struct {
		url, display string
		ssh          bool
	}{
		{"git@github.com:someone/example.git", "ssh://github.com/someone/example.git", true},
		{"ssh://user@code.test:2222/group/app.git", "ssh://code.test:2222/group/app.git", true},
		{"https://me:secret@example.test/group/repo?auth=bad#frag", "https://example.test/group/repo", false},
		{"helper::custom", "", false},
		{"git@host:x\nsecond", "", false},
	} {
		label, ssh := pushLabel(c.url)
		if label != c.display || ssh != c.ssh {
			t.Fatalf("%s, ssh=%t", label, ssh)
		}
	}
}

func TestReviewPushWithoutNetwork(t *testing.T) {
	dir := t.TempDir()
	t.Setenv("HOME", dir)
	t.Setenv("GIT_CONFIG_NOSYSTEM", "1")
	t.Setenv("GIT_ALLOW_PROTOCOL", "file")
	t.Setenv("SSH_AUTH_SOCK", "")
	t.Setenv("GIT_SSH_COMMAND", "")
	t.Setenv("GIT_SSH", "")
	git := func(args ...string) {
		t.Helper()
		if _, err := runGitCmd(dir, args...); err != nil {
			t.Fatal(args, err)
		}
	}
	git("init", "-b", "test-dev")
	git("-c", "user.name=test", "-c", "user.email=test@example.invalid", "commit", "--allow-empty", "-m", "fixture")
	git("remote", "add", "origin", "https://example.invalid/origin.git")
	git("remote", "add", "fork", "https://example.invalid/fork.git")
	git("config", "remote.pushDefault", "fork")
	git("remote", "set-url", "--push", "fork", "git@example.invalid:project/app.git")
	git("remote", "set-url", "--add", "--push", "fork", "ssh://git@example.invalid:2022/project/copy.git")
	info := pushInfo(dir)
	if info.Review == "" || info.Remote != "fork" || !info.SSH || info.AgentSocket || info.SSHConfig || info.CustomSSH ||
		len(info.Destinations) != 2 || info.Destinations[0] != "ssh://example.invalid/project/app.git" {
		t.Fatalf("unexpected preview: %+v", info)
	}
	git("config", "branch.test-dev.pushRemote", "origin")
	if _, err := PushReviewed(dir, info.Review); err == nil {
		t.Fatal("accepted changed remote")
	}
	next := pushInfo(dir)
	if next.Remote != "origin" || next.SSH {
		t.Fatal(next)
	}
	git("-c", "user.name=test", "-c", "user.email=test@example.invalid", "commit", "--allow-empty", "-m", "changed")
	if _, err := PushReviewed(dir, next.Review); err == nil {
		t.Fatal("accepted changed HEAD")
	}
	// Prove the confirmed operation works for a newly created branch, only against a local, bare fixture.
	target := filepath.Join(t.TempDir(), "target.git")
	git("init", "--bare", target)
	git("remote", "set-url", "--push", "origin", target)
	current := pushInfo(dir)
	if current.Review == "" || current.Destinations[0] != target {
		t.Fatal(current)
	}
	if _, err := PushReviewed(dir, current.Review); err != nil {
		t.Fatal(err)
	}
	if _, err := os.Stat(filepath.Join(target, "refs", "heads", "test-dev")); err != nil {
		t.Fatal(err)
	}
}
