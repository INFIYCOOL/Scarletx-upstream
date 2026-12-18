package handlers

import (
	"context"
	"encoding/json"
	"io/fs"
	"net/http/httptest"
	"os"
	"path/filepath"
	"strings"
	"testing"
	"testing/fstest"
	"unicode/utf8"
)

func TestProjectFindBoundedLiteralAndUnicode(t *testing.T) {
	tree := fstest.MapFS{
		"src/example.kt":    {Data: []byte("ignored\n👋 test A+B\n")},
		"src/example.bin":   {Data: []byte("a+b\x00")},
		"src/.env":          {Data: []byte("a+b")},
		"src/link":          {Mode: fs.ModeSymlink, Data: []byte("example.kt")},
		"build/example.kt":  {Data: []byte("a+b")},
		"vendor/example.kt": {Data: []byte("a+b")},
		".git/log":          {Data: []byte("a+b")},
	}
	q := findRequest{Query: "a+b"}
	r := findInProject(context.Background(), tree, q.pattern(), false)
	if r.Partial || len(r.Hits) != 1 || r.Hits[0].Path != "src/example.kt" || r.Hits[0].Column != 9 || r.Hits[0].Line != 2 {
		t.Fatal(r)
	}
	q.MatchCase = true
	if len(findInProject(context.Background(), tree, q.pattern(), false).Hits) != 0 {
		t.Fatal("case")
	}
	q.Query = "example"
	if hits := findInProject(context.Background(), tree, q.pattern(), true).Hits; len(hits) != 1 || hits[0].Preview != "" {
		t.Fatal(hits)
	}
	q.Query = "abc"
	tree["long.txt"] = &fstest.MapFile{Data: []byte(strings.Repeat("💡", 42) + "abc" + strings.Repeat("💡", 100))}
	tree["many.txt"] = &fstest.MapFile{Data: []byte(strings.Repeat("abc\n", 300))}
	r = findInProject(context.Background(), tree, q.pattern(), false)
	if len(r.Hits) != maxProjectHits || !r.Partial || !utf8.ValidString(r.Hits[0].Preview) || r.Hits[0].Column != 85 {
		t.Fatal("truncation")
	}
	ctx, cancel := context.WithCancel(context.Background())
	cancel()
	if res := findInProject(ctx, tree, q.pattern(), false); !res.Partial || len(res.Hits) != 0 {
		t.Fatal("cancellation")
	}
}

func TestProjectFindHTTP(t *testing.T) {
	dir := t.TempDir()
	if err := os.WriteFile(filepath.Join(dir, "main.txt"), []byte("text"), 0600); err != nil {
		t.Fatal(err)
	}
	if err := os.Symlink(filepath.Join(dir, "main.txt"), filepath.Join(dir, "copy.txt")); err != nil {
		t.Fatal(err)
	}
	for _, test := range []struct {
		method, dir, query string
		status             int
	}{
		{"POST", dir, "text", 200}, {"GET", dir, "text", 405}, {"POST", "/", "text", 400}, {"POST", dir, "", 400},
		{"POST", dir, "\n", 400}, {"POST", dir, strings.Repeat("x", 8192), 400},
	} {
		data, _ := json.Marshal(findRequest{Dir: test.dir, Query: test.query})
		req := httptest.NewRequest(test.method, "/api/ide/find", strings.NewReader(string(data)))
		w := httptest.NewRecorder()
		new(Handler).ProjectFindHandler(w, req)
		if w.Code != test.status {
			t.Fatalf("status %d expected %d", w.Code, test.status)
		}
		if test.status == 200 {
			var result projectHits
			if w.Header().Get("Cache-Control") != "no-store" || json.Unmarshal(w.Body.Bytes(), &result) != nil || len(result.Hits) != 1 || result.Hits[0].Path != "main.txt" {
				t.Fatal(w.Body.String())
			}
		}
	}
}
