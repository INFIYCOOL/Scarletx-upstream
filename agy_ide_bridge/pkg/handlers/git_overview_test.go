package handlers

import (
	"bytes"
	"encoding/json"
	"net/http"
	"net/http/httptest"
	"os/exec"
	"testing"
)

func TestGitOverviewRequiresProjectAndCurrentApproval(t *testing.T) {
	t.Setenv("HOME", t.TempDir())
	t.Setenv("GIT_CONFIG_NOSYSTEM", "1")
	t.Setenv("GIT_ALLOW_PROTOCOL", "file")
	dir := t.TempDir()
	h := &Handler{}
	mux := http.NewServeMux()
	mux.HandleFunc("POST /api/git/overview", h.GitOverviewHandler)
	request := func(project, review string, want int) []byte {
		t.Helper()
		data, _ := json.Marshal(map[string]string{"project": project, "review": review})
		w := httptest.NewRecorder()
		mux.ServeHTTP(w, httptest.NewRequest("POST", "/api/git/overview", bytes.NewReader(data)))
		if w.Code != want {
			t.Fatalf("HTTP %d, want %d", w.Code, want)
		}
		return w.Body.Bytes()
	}
	request("", "", http.StatusBadRequest)
	request(dir, "", http.StatusUnprocessableEntity)
	git := func(args ...string) {
		t.Helper()
		cmd := exec.Command("git", args...)
		cmd.Dir = dir
		if data, err := cmd.CombinedOutput(); err != nil {
			t.Fatalf("git: %v, %s", err, data)
		}
	}
	git("init", "-b", "work")
	git("remote", "add", "origin", "https://user:token@code.test/repo")
	data := request(dir, "", http.StatusOK)
	var response struct {
		Push   struct{ Branch, TargetBranch, Review string }
		Fork   struct{ State, URL string }
		Review string
	}
	if err := json.Unmarshal(data, &response); err != nil {
		t.Fatal(err)
	}
	if response.Push.Branch != "work" || response.Push.TargetBranch != "work" || response.Fork.State != "cached" ||
		response.Fork.URL != "https://code.test/repo" || bytes.Contains(data, []byte("token@")) ||
		response.Review == "" || response.Push.Review == "" || response.Push.Review == response.Review {
		t.Fatal("missing or unsafe preview")
	}
	request(dir, response.Push.Review, http.StatusConflict)
	git("remote", "set-url", "origin", "https://code.test/changed")
	request(dir, response.Review, http.StatusConflict)
}
