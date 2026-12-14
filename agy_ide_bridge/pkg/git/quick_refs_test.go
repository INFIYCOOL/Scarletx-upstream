package git

import (
	"reflect"
	"testing"
)

func TestQuickRefs(t *testing.T) {
	dir, git := overviewFixture(t)
	git("remote", "add", "gitea", "ssh://example.invalid/repo.git")
	git("branch", "feature/name")
	git("update-ref", "refs/remotes/origin/feature/name", "HEAD")
	got, ok := ReadQuickRefs(dir)
	want := QuickRefs{
		Local:    []string{"feature/name", "main", "work-dev"},
		Remotes:  []string{"gitea", "origin"},
		Tracking: []string{"origin/feature/name", "origin/main", "origin/work-dev"},
	}
	if !ok || !reflect.DeepEqual(got, want) {
		t.Fatalf("unexpected git choices %#v", got)
	}
	if _, ok := ReadQuickRefs(t.TempDir()); ok {
		t.Fatal("expected a missing repo to be distinguishable from an empty repo")
	}
}
