package handlers

import (
	"net/http"
	"net/http/httptest"
	"os"
	"path/filepath"
	"strings"
	"testing"
)

func TestToolEnvironmentFiltersValuesAndKeepsPathOrder(t *testing.T) {
	dir := t.TempDir()
	if err := os.WriteFile(filepath.Join(dir, "javac"), []byte("never run"), 0755); err != nil {
		t.Fatal(err)
	}
	t.Setenv("PATH", strings.Join([]string{dir, dir + "/gone", dir}, string(os.PathListSeparator)))
	t.Setenv("AG_TEST_TOKEN", "top-secret")
	t.Setenv("ANDROID_HOME", dir)
	t.Setenv("DISPLAY", ":3.0")
	t.Setenv("ANDROID_SDK_ROOT", "")
	t.Setenv("GRADLE_HOME", "/x\nAGV\tNAME\tFORGED")
	t.Setenv("JAVA_HOME", "https://private:password@hostname")
	rec := httptest.NewRecorder()
	(&Handler{}).ToolEnvironmentHandler(rec, httptest.NewRequest(http.MethodGet, "/api/tools/environment?key=AG_TEST_TOKEN", nil))
	body := rec.Body.String()
	if !strings.Contains(body, "VAR\tDISPLAY\tpresent\t:3.0\n") {
		t.Fatal("local display missing")
	}
	for _, want := range []string{"AGV\tNAME\tAG_TEST_TOKEN\n", "VAR\tANDROID_HOME\tdir\t" + dir, "VAR\tANDROID_SDK_ROOT\tempty\n", "PATH\tabsent\t" + dir + "/gone", "AGV\tEND\n"} {
		if !strings.Contains(body, want) {
			t.Errorf("missing %q", want)
		}
	}
	for _, forbidden := range []string{"top-secret", "password", "FORGED", "never run"} {
		if strings.Contains(body, forbidden) {
			t.Fatal("unexpected value in environment response")
		}
	}
	if rec.Header().Get("Cache-Control") != "no-store" || strings.Count(body, "TOOL\tjavac\t") != 2 {
		t.Fatal("unexpected caching or PATH order")
	}
	rec = httptest.NewRecorder()
	(&Handler{}).ToolEnvironmentHandler(rec, httptest.NewRequest(http.MethodPost, "/", nil))
	if rec.Code != http.StatusMethodNotAllowed {
		t.Fatal(rec.Code)
	}
}
