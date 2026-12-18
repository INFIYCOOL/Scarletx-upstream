package handlers

import (
	"context"
	"encoding/json"
	"net/http"
	"net/http/httptest"
	"net/url"
	"os"
	"path/filepath"
	"strings"
	"testing"
	"testing/fstest"
)

func TestProjectSymbolsReadLocalDeclarationsOnly(t *testing.T) {
	project, outside := t.TempDir(), t.TempDir()
	write := func(dir, file, text string) {
		p := filepath.Join(dir, file)
		if err := os.MkdirAll(filepath.Dir(p), 0755); err != nil {
			t.Fatal(err)
		}
		if err := os.WriteFile(p, []byte(text), 0600); err != nil {
			t.Fatal(err)
		}
	}
	write(project, "app/A.kt", "private val hidden = \"confidential\"\n  fun greet() = Unit\n// fun comment()\n")
	write(project, "app/test.py", "async def helper():\n    pass")
	write(project, "app/Main.java", "public class Main {\n    public static void start(String[] args) {\n        return work();\n}\n}")
	write(project, "main.go", "func (client *Client) Run() {}\n")
	write(project, "src/abc.ts", "export async function fetchDetails() {}")
	write(project, "lib.cpp", "static int add(int, int);")
	write(project, "generated/build.kt", "object Omitted")
	write(project, ".git/data.kt", "object Omitted")
	write(project, "app/blob.kt", "object Omitted\n\x00")
	write(outside, "Other.kt", "object Omitted")
	if err := os.Symlink(filepath.Join(outside, "Other.kt"), filepath.Join(project, "link.kt")); err != nil {
		t.Log(err)
	}
	rec := httptest.NewRecorder()
	(&Handler{}).ProjectSymbolsHandler(rec, httptest.NewRequest(http.MethodGet, "/api/ide/symbols?dir="+url.QueryEscape(project), nil))
	var result projectSymbols
	if err := json.Unmarshal(rec.Body.Bytes(), &result); err != nil {
		t.Fatal(err)
	}
	if rec.Code != 200 || result.Partial || rec.Header().Get("Cache-Control") != "no-store" {
		t.Fatal(rec.Code, result.Partial)
	}
	names := map[string]bool{}
	for _, symbol := range result.Symbols {
		if filepath.IsAbs(symbol.Path) || symbol.Column < 1 || symbol.Line < 1 {
			t.Fatal(symbol)
		}
		if symbol.Name == "greet" && (symbol.Line != 2 || symbol.Column != 7 || symbol.Path != "app/A.kt") {
			t.Fatal(symbol)
		}
		names[symbol.Name] = true
	}
	for _, expected := range []string{"hidden", "greet", "helper", "Main", "start", "Run", "fetchDetails", "add"} {
		if !names[expected] {
			t.Errorf("missing %s", expected)
		}
	}
	if strings.Contains(rec.Body.String(), "confidential") || len(result.Symbols) != 8 {
		t.Fatal(result)
	}
}

func TestProjectSymbolsLimits(t *testing.T) {
	tree := fstest.MapFS{"all.kt": {Data: []byte(strings.Repeat("fun alpha() = 0\n", maxSymbols+2))}}
	if out := scanSourceSymbols(context.Background(), tree); !out.Partial || len(out.Symbols) != maxSymbols {
		t.Fatal(out.Partial, len(out.Symbols))
	}
	ctx, cancel := context.WithCancel(context.Background())
	cancel()
	if out := scanSourceSymbols(ctx, tree); !out.Partial || len(out.Symbols) != 0 {
		t.Fatal(out.Partial, len(out.Symbols))
	}
	for _, dir := range []string{"", "..", "/"} {
		rec := httptest.NewRecorder()
		(&Handler{}).ProjectSymbolsHandler(rec, httptest.NewRequest(http.MethodGet, "/api/ide/symbols?dir="+url.QueryEscape(dir), nil))
		if rec.Code != http.StatusBadRequest {
			t.Fatal(dir, rec.Code)
		}
	}
}

func TestProjectSymbolsCheckout(t *testing.T) {
	project := os.Getenv("ANTIGEM_TEST_PROJECT")
	if project == "" {
		t.Skip("set ANTIGEM_TEST_PROJECT for an integration check")
	}
	h := &Handler{}
	rec := httptest.NewRecorder()
	h.ProjectSymbolsHandler(rec, httptest.NewRequest(http.MethodGet, "/api/ide/symbols?dir="+url.QueryEscape(filepath.Join(project, "app/src/main/java/ai/antigem/ui/ide")), nil))
	if rec.Code != 200 || !strings.Contains(rec.Body.String(), `"name":"IdeScreen"`) || !strings.Contains(rec.Body.String(), `"name":"CodeEditorView"`) {
		t.Fatal("missing IDE declarations")
	}
}
