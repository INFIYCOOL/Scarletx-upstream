package handlers

import (
	"fmt"
	"net/http"
	"os"
	"path/filepath"
	"regexp"
	"runtime"
	"strings"
)

// Only development paths and local X displays have values. The client cannot request arbitrary keys.
var developmentPaths = []string{
	"HOME", "PREFIX", "JAVA_HOME", "ANDROID_HOME", "ANDROID_SDK_ROOT", "ANDROID_USER_HOME",
	"ANDROID_NDK_HOME", "ANDROID_NDK_ROOT", "NDK_HOME", "GRADLE_HOME", "GRADLE_USER_HOME",
	"CMAKE_HOME", "FLUTTER_ROOT", "GOPATH", "GOROOT", "CARGO_HOME", "TMPDIR", "XDG_RUNTIME_DIR", "DISPLAY",
}
var developmentTools = []string{
	"java", "javac", "sdkmanager", "adb", "fastboot", "aapt2", "zipalign", "apksigner", "ndk-build",
	"clang", "cmake", "ninja", "gradle", "adev", "flutter", "node", "go", "kotlinc", "git",
}
var envName = regexp.MustCompile(`^[A-Za-z_][A-Za-z0-9_]{0,127}$`)
var localDisplay = regexp.MustCompile(`^:[0-9]{1,5}(\.[0-9]{1,5})?$`)

func cleanEnvironmentPath(s string) bool {
	return len(s) <= 4096 && !strings.ContainsAny(s, "\t\r\n") && !strings.Contains(s, "://")
}

func directoryState(path string) string {
	if st, err := os.Stat(path); err == nil && st.IsDir() {
		return "dir"
	}
	return "absent"
}

// ToolEnvironmentHandler reports this process. A terminal opened later can have a different PATH.
// The text records match the Android shell probe and never include raw env or process arguments.
func (h *Handler) ToolEnvironmentHandler(w http.ResponseWriter, r *http.Request) {
	if r.Method != http.MethodGet {
		http.Error(w, "method", http.StatusMethodNotAllowed)
		return
	}
	w.Header().Set("Content-Type", "text/plain; charset=utf-8")
	w.Header().Set("Cache-Control", "no-store")
	row := func(fields ...string) {
		fmt.Fprintln(w, "AGV\t"+strings.Join(fields, "\t"))
	}
	row("META", "arch", runtime.GOARCH)
	row("META", "os", runtime.GOOS)
	if cwd, err := os.Getwd(); err == nil && cleanEnvironmentPath(cwd) {
		row("META", "cwd", cwd)
	}
	for _, entry := range os.Environ() {
		name, _, _ := strings.Cut(entry, "=")
		if envName.MatchString(name) {
			row("NAME", name)
		}
	}
	for _, name := range developmentPaths {
		value, ok := os.LookupEnv(name)
		switch {
		case !ok:
			row("VAR", name, "unset")
		case value == "":
			row("VAR", name, "empty")
		case name == "DISPLAY" && localDisplay.MatchString(value):
			row("VAR", name, "present", value)
		case name == "DISPLAY":
			row("VAR", name, "hidden")
		case !filepath.IsAbs(value) || !cleanEnvironmentPath(value):
			row("VAR", name, "hidden")
		default:
			row("VAR", name, directoryState(value), value)
		}
	}
	if path, ok := os.LookupEnv("PATH"); ok && cleanEnvironmentPath(path) {
		for _, dir := range strings.Split(path, string(os.PathListSeparator)) {
			if dir == "" {
				dir = "."
			}
			state := directoryState(dir)
			row("PATH", state, dir)
			if state != "dir" {
				continue
			}
			for _, name := range developmentTools {
				file := filepath.Join(dir, name)
				if st, err := os.Stat(file); err != nil || !st.Mode().IsRegular() || st.Mode()&0111 == 0 {
					continue
				}
				real, err := filepath.EvalSymlinks(file)
				if err != nil || !cleanEnvironmentPath(real) {
					real = file
				}
				row("TOOL", name, file, real)
			}
		}
	}
	row("END")
}
