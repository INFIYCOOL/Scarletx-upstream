package handlers

import (
	"bytes"
	"context"
	_ "embed"
	"io"
	"io/fs"
	"net/http"
	"os"
	"path/filepath"
	"regexp"
	"strings"
	"time"
	"unicode/utf8"
)

//go:embed editorassets/ide/declarations.rules
var declarationRules string

var sourcePatterns = func() map[string][]*regexp.Regexp {
	patterns := make(map[string][]*regexp.Regexp)
	for _, line := range strings.Split(declarationRules, "\n") {
		if line == "" || strings.HasPrefix(line, "#") {
			continue
		}
		exts, pattern, ok := strings.Cut(strings.TrimSpace(line), " ")
		if !ok {
			panic("invalid declaration rule")
		}
		rule := regexp.MustCompile(pattern)
		for _, ext := range strings.Split(exts, ",") {
			patterns[ext] = append(patterns[ext], rule)
		}
	}
	return patterns
}()

type sourceSymbol struct {
	Path   string `json:"path"`
	Name   string `json:"name"`
	Line   int    `json:"line"`
	Column int    `json:"column"`
}

type projectSymbols struct {
	Symbols []sourceSymbol `json:"symbols"`
	Partial bool           `json:"partial"`
}

const (
	maxSymbols     = 6000
	maxSourceSize  = 512 << 10
	maxSourceBytes = 20 << 20
	maxSymbolBytes = 1500 << 10
)

func readSymbolLine(line []byte, patterns []*regexp.Regexp) (string, int) {
	if len(line) > 1024 || len(bytes.TrimSpace(line)) == 0 {
		return "", 0
	}
	trimmed := bytes.TrimSpace(line)
	if bytes.HasPrefix(trimmed, []byte("return ")) || bytes.HasPrefix(trimmed, []byte("throw ")) ||
		bytes.HasPrefix(trimmed, []byte("new ")) || bytes.HasPrefix(trimmed, []byte("else ")) {
		return "", 0
	}
	for _, rule := range patterns {
		match := rule.FindSubmatchIndex(line)
		if len(match) == 4 && match[2] >= 0 {
			// The declaration prefixes are ASCII. Columns in the editor start at 1.
			return string(line[match[2]:match[3]]), match[2] + 1
		}
	}
	return "", 0
}

func skipSourceDirectory(path, name string) bool {
	if strings.HasPrefix(name, ".") || strings.Count(path, "/") > 24 {
		return true
	}
	switch name {
	case "build", "out", "vendor", "node_modules", "target", "dist", "__pycache__", "Pods", "third_party", "third-party", "generated":
		return true
	}
	return false
}

// Scan only on an explicit request. Do not follow symlinks, execute project code, or send source lines.
func scanSourceSymbols(ctx context.Context, tree fs.FS) projectSymbols {
	result := projectSymbols{Symbols: []sourceSymbol{}}
	files, entries, scanned, output := 0, 0, 0, 0
	err := fs.WalkDir(tree, ".", func(path string, entry fs.DirEntry, err error) error {
		entries++
		if ctx.Err() != nil || files >= 2000 || entries > 30000 || scanned >= maxSourceBytes {
			result.Partial = true
			return fs.SkipAll
		}
		if err != nil {
			result.Partial = true
			return nil
		}
		if path == "." {
			return nil
		}
		name := entry.Name()
		if entry.Type()&fs.ModeSymlink != 0 {
			return nil
		}
		if entry.IsDir() {
			if skipSourceDirectory(path, name) {
				return fs.SkipDir
			}
			return nil
		}
		patterns := sourcePatterns[strings.ToLower(strings.TrimPrefix(filepath.Ext(name), "."))]
		if len(patterns) == 0 || strings.HasPrefix(name, ".") || !entry.Type().IsRegular() ||
			len(path) > 768 || strings.ContainsAny(path, ":\\\n\r\t") || !utf8.ValidString(path) {
			return nil
		}
		info, err := entry.Info()
		if err != nil || !info.Mode().IsRegular() || info.Size() > maxSourceSize {
			result.Partial = true
			return nil
		}
		files++
		file, err := tree.Open(path)
		if err != nil {
			result.Partial = true
			return nil
		}
		data, err := io.ReadAll(io.LimitReader(file, maxSourceSize+1))
		file.Close()
		scanned += len(data)
		if err != nil || len(data) > maxSourceSize {
			result.Partial = true
			return nil
		}
		if bytes.IndexByte(data, 0) >= 0 || !utf8.Valid(data) {
			return nil
		}
		line := 0
		for raw := range bytes.Lines(data) {
			line++
			if ctx.Err() != nil {
				result.Partial = true
				return fs.SkipAll
			}
			symbol, col := readSymbolLine(raw, patterns)
			if symbol == "" {
				continue
			}
			// Include room for JSON escaping of unusual file names and field names.
			output += 6*len(path) + len(symbol) + 76
			if len(result.Symbols) >= maxSymbols || output > maxSymbolBytes {
				result.Partial = true
				return fs.SkipAll
			}
			result.Symbols = append(result.Symbols, sourceSymbol{Path: path, Name: symbol, Line: line, Column: col})
		}
		return nil
	})
	if err != nil {
		result.Partial = true
	}
	return result
}

func (h *Handler) ProjectSymbolsHandler(w http.ResponseWriter, r *http.Request) {
	if r.Method != http.MethodGet {
		http.Error(w, "method", http.StatusMethodNotAllowed)
		return
	}
	project := filepath.Clean(expandHome(r.URL.Query().Get("dir")))
	if !filepath.IsAbs(project) || filepath.Dir(project) == project {
		http.Error(w, "project required", http.StatusBadRequest)
		return
	}
	root, err := os.OpenRoot(project)
	if err != nil {
		http.Error(w, "project unavailable", http.StatusNotFound)
		return
	}
	defer root.Close()
	ctx, cancel := context.WithTimeout(r.Context(), 6*time.Second)
	defer cancel()
	w.Header().Set("Cache-Control", "no-store")
	writeJSON(w, http.StatusOK, scanSourceSymbols(ctx, root.FS()))
}
