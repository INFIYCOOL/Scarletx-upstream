package main

import (
	"bytes"
	"io"
	"net"
	"net/http"
	"os"
	"path/filepath"
	"strings"
	"testing"
	"time"

	"golang.org/x/net/http2"
)

func TestGuestIDERejectsBadPrefaceOrWorkspace(t *testing.T) {
	t.Setenv("HOME", t.TempDir())
	for _, raw := range []string{"", strings.Repeat("x", 96), strings.Repeat("a", 96)} {
		if guestIDE(strings.NewReader(raw), io.Discard) == nil {
			t.Fatal("unexpected session")
		}
	}
}

func TestGuestIDEPrivateSession(t *testing.T) {
	home := t.TempDir()
	t.Setenv("HOME", home)
	root := filepath.Join(home, "projects")
	if err := os.MkdirAll(filepath.Join(root, "demo"), 0700); err != nil {
		t.Fatal(err)
	}
	t.Chdir(root)
	if os.Getuid() == 0 {
		if guestIDE(strings.NewReader(strings.Repeat("a", 96)), io.Discard) == nil {
			t.Fatal("accepted root")
		}
		return
	}
	client, pipe := net.Pipe()
	defer client.Close()
	defer pipe.Close()
	_ = client.SetDeadline(time.Now().Add(10 * time.Second))
	exit := make(chan error, 1)
	go func() { exit <- guestIDE(pipe, pipe) }()
	secret, challenge := strings.Repeat("ab", 32), strings.Repeat("cd", 16)
	if _, err := io.WriteString(client, secret+challenge); err != nil {
		t.Fatal(err)
	}
	conn, err := (&http2.Transport{}).NewClientConn(client)
	if err != nil {
		t.Fatal(err)
	}
	request := func(path, body, key string, status int, contains string) {
		t.Helper()
		method := "GET"
		if body != "" {
			method = "POST"
		}
		req, err := http.NewRequest(method, "http://guest.invalid"+path, strings.NewReader(body))
		if err != nil {
			t.Fatal(err)
		}
		if key != "" {
			req.Header.Set("Authorization", "Bearer "+key)
		}
		resp, err := conn.RoundTrip(req)
		if err != nil {
			t.Error(err)
			return
		}
		defer resp.Body.Close()
		data, err := io.ReadAll(resp.Body)
		if err != nil || resp.StatusCode != status || !bytes.Contains(data, []byte(contains)) || bytes.Contains(data, []byte(secret)) {
			t.Errorf("wrong response for %s: %d (%v)", path, resp.StatusCode, err)
		}
	}
	request("/api/health", "", "", 401, "")
	request("/api/projects", "", strings.Repeat("0", 64), 401, "")
	request("/api/health", "", secret, 200, challenge)
	const prepare = "/api/workspace/prepare"
	request(prepare, "echo rejected", "", 401, "")
	request(prepare, "bad\x00input", secret, 400, "")
	request(prepare, strings.Repeat("x", 256<<10+1), secret, 400, "")
	request(prepare, "echo ok", secret, 200, ".antigem-jobs-")
	files, _ := filepath.Glob(filepath.Join(home, ".antigem-jobs-*", "run-*"))
	if len(files) != 1 {
		t.Fatal("expected exactly one prepared script")
	}
	info, err := os.Stat(files[0])
	if err != nil || info.Mode().Perm() != 0600 || info.Size() != 7 {
		t.Fatal("guest script was not private")
	}
	request("/api/projects", "", secret, 200, "demo")
	request("/api/file/save", "{\"path\":\"demo/test.txt\",\"expectedHash\":\"NEW\",\"content\":\"first\"}", "", 401, "")
	request("/api/file/save", "{\"path\":\"demo/test.txt\",\"expectedHash\":\"NEW\",\"content\":\"first\"}", secret, 200, "hash")
	request("/api/file/save", "{\"path\":\"demo/test.txt\",\"expectedHash\":\"NEW\",\"content\":\"later\"}", secret, 409, "conflict")
	request("/api/file/read?path=demo/test.txt", "", secret, 200, "first")
	for _, path := range []string{"/api/term/list", "/api/shutdown", "/api/mcp/config", "/api/auth/start-login"} {
		request(path, "", secret, 404, "")
	}
	_ = client.Close()
	select {
	case err := <-exit:
		if err != nil {
			t.Error(err)
		}
	case <-time.After(3 * time.Second):
		t.Fatal("session survived EOF")
	}
	if _, err := os.Stat(filepath.Join(home, ".antigem_bridge", "csrf_token.txt")); !os.IsNotExist(err) {
		t.Fatal("persistent token")
	}
	if _, err := os.Stat(filepath.Dir(files[0])); !os.IsNotExist(err) {
		t.Fatal("abandoned scripts survived disconnect")
	}
}
