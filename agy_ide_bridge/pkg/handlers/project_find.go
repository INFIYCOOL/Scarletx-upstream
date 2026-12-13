package handlers

import (
	"bytes"
	"context"
	"encoding/json"
	"io"
	"io/fs"
	"net/http"
	"os"
	"path/filepath"
	"regexp"
	"strings"
	"time"
	"unicode"
	"unicode/utf16"
	"unicode/utf8"
)

const maxProjectHits = 200

type findRequest struct {
	Dir       string `json:"dir"`
	Query     string `json:"query"`
	Files     bool   `json:"files"`
	MatchCase bool   `json:"matchCase"`
}

type projectHit struct {
	Path    string `json:"path"`
	Line    int    `json:"line"`
	Column  int    `json:"column"`
	Preview string `json:"preview"`
}

type projectHits struct {
	Hits    []projectHit `json:"hits"`
	Partial bool         `json:"partial"`
}

func (q findRequest) pattern() *regexp.Regexp {
	if strings.TrimSpace(q.Query) == "" || len(q.Query) > 512 || strings.IndexFunc(q.Query, unicode.IsControl) >= 0 {
		return nil
	}
	text := regexp.QuoteMeta(q.Query)
	if !q.MatchCase {
		text = "(?i)" + text
	}
	re, _ := regexp.Compile(text)
	return re
}

// Return one short excerpt per matching line. Sora uses UTF-16 offsets, not byte counts.
func lineHit(path string, number int, line []byte, at int) projectHit {
	column := 1
	for _, r := range string(line[:at]) {
		column += utf16.RuneLen(r)
	}
	start := max(0, at-60)
	for start > 0 && !utf8.RuneStart(line[start]) {
		start--
	}
	end := min(len(line), at+180)
	for end < len(line) && !utf8.RuneStart(line[end]) {
		end++
	}
	return projectHit{path, number, column, strings.TrimSpace(string(line[start:end]))}
}

// No external processes, shell expansion or retained index. A file-name search reads only candidate files.
func findInProject(ctx context.Context, tree fs.FS, re *regexp.Regexp, files bool) projectHits {
	result := projectHits{Hits: []projectHit{}}
	count, total, entries := 0, 0, 0
	err := fs.WalkDir(tree, ".", func(path string, d fs.DirEntry, err error) error {
		entries++
		if ctx.Err() != nil || count >= 4000 || entries > 30000 || total >= 48<<20 || len(result.Hits) >= maxProjectHits {
			result.Partial = true
			return fs.SkipAll
		}
		if err != nil {
			result.Partial = true
			return nil
		}
		if path == "." || d.Type()&fs.ModeSymlink != 0 {
			return nil
		}
		if d.IsDir() {
			if skipSourceDirectory(path, d.Name()) {
				return fs.SkipDir
			}
			return nil
		}
		if strings.HasPrefix(d.Name(), ".") || !d.Type().IsRegular() || !utf8.ValidString(path) ||
			len(path) > 768 || strings.ContainsAny(path, ":\\") || strings.IndexFunc(path, unicode.IsControl) >= 0 ||
			files && !re.MatchString(path) {
			return nil
		}
		info, err := d.Info()
		if err != nil || !info.Mode().IsRegular() {
			result.Partial = true
			return nil
		}
		if info.Size() > maxSourceSize {
			result.Partial = true
			return nil
		}
		count++
		f, err := tree.Open(path)
		if err != nil {
			result.Partial = true
			return nil
		}
		data, err := io.ReadAll(io.LimitReader(f, maxSourceSize+1))
		f.Close()
		total += len(data)
		if err != nil || len(data) > maxSourceSize {
			result.Partial = true
			return nil
		}
		if bytes.IndexByte(data, 0) >= 0 || !utf8.Valid(data) {
			return nil
		}
		if files {
			result.Hits = append(result.Hits, projectHit{Path: path, Line: 1, Column: 1})
			return nil
		}
		number := 0
		for line := range bytes.Lines(data) {
			number++
			if match := re.FindIndex(line); match != nil {
				result.Hits = append(result.Hits, lineHit(path, number, line, match[0]))
				if len(result.Hits) >= maxProjectHits {
					result.Partial = true
					return fs.SkipAll
				}
			}
		}
		return nil
	})
	if err != nil {
		result.Partial = true
	}
	return result
}

// POST keeps the user's search text out of URL histories. Other clients still use /api/search unchanged.
func (h *Handler) ProjectFindHandler(w http.ResponseWriter, r *http.Request) {
	if r.Method != http.MethodPost {
		http.Error(w, "method", http.StatusMethodNotAllowed)
		return
	}
	w.Header().Set("Cache-Control", "no-store")
	var q findRequest
	data, err := io.ReadAll(http.MaxBytesReader(w, r.Body, 8192))
	if err != nil || json.Unmarshal(data, &q) != nil {
		http.Error(w, "request", 400)
		return
	}
	re := q.pattern()
	project := filepath.Clean(expandHome(q.Dir))
	if re == nil || !filepath.IsAbs(project) || filepath.Dir(project) == project {
		http.Error(w, "project and text required", 400)
		return
	}
	root, err := os.OpenRoot(project)
	if err != nil {
		http.Error(w, "project unavailable", 404)
		return
	}
	defer root.Close()
	ctx, cancel := context.WithTimeout(r.Context(), 6*time.Second)
	defer cancel()
	writeJSON(w, http.StatusOK, findInProject(ctx, root.FS(), re, q.Files))
}
