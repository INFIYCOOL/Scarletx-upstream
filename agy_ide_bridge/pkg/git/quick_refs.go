package git

import "strings"

// QuickRefs returns names only. Include configured remotes even before the first fetch.
type QuickRefs struct {
	Local    []string `json:"local"`
	Remotes  []string `json:"remotes"`
	Tracking []string `json:"tracking"`
}

func ReadQuickRefs(dir string) (QuickRefs, bool) {
	refs := QuickRefs{Local: []string{}, Remotes: []string{}, Tracking: []string{}}
	d, err := cleanDir(dir)
	if err != nil || value(d, "rev-parse", "--git-dir") == "" {
		return refs, false
	}
	if names := value(d, "remote"); names != "" {
		refs.Remotes = strings.Split(names, "\n")
	}
	lines := value(d, "for-each-ref", "--format=%(refname)", "refs/heads", "refs/remotes")
	for _, ref := range strings.Split(lines, "\n") {
		if name, ok := strings.CutPrefix(ref, "refs/heads/"); ok {
			refs.Local = append(refs.Local, name)
		} else if name, ok := strings.CutPrefix(ref, "refs/remotes/"); ok && !strings.HasSuffix(name, "/HEAD") {
			refs.Tracking = append(refs.Tracking, name)
		}
	}
	return refs, true
}
