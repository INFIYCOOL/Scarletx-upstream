package git

import (
	"context"
	"crypto/sha256"
	"encoding/hex"
	"errors"
	"os"
	"os/exec"
	"regexp"
	"strconv"
	"strings"
	"sync"
	"time"

	"gemini-server/pkg/models"
)

// Addresses are labels, not transports. Never put raw URLs, SSH logs or
// network error text in the response.
type Site struct {
	defaultBranch string
	defaultTip    string
	URL           string `json:"url,omitempty"`
	State         string `json:"state"`
	Active        string `json:"active,omitempty"`
	Base          string `json:"base,omitempty"`
	BaseUnknown   bool   `json:"baseUnknown,omitempty"`
	Key           string `json:"key,omitempty"`
	Recognized    bool   `json:"recognized,omitempty"`
	ViaAgent      bool   `json:"viaAgent,omitempty"`
}

type Distance struct {
	State    string   `json:"state"`
	Ahead    int      `json:"ahead"`
	Behind   int      `json:"behind"`
	Subjects []string `json:"subjects,omitempty"`
}

type Overview struct {
	Push       *models.GitPushInfo `json:"push"`
	BaseBranch string              `json:"baseBranch"`
	Local      Site                `json:"local"`
	Fork       Site                `json:"fork"`
	Original   Site                `json:"original"`
	Mirror     Site                `json:"mirror"`
	Compare    map[string]Distance `json:"compare"`
	Review     string              `json:"review"`
}

var ErrOverviewChanged = errors.New("project or comparison targets changed")

func value(dir string, args ...string) string {
	// A partial clone may otherwise try to fetch a missing server commit.
	cmd := gitCommand(args...)
	cmd.Dir = dir
	cmd.Env = append(getEnv(), "GIT_NO_LAZY_FETCH=1", "GIT_OPTIONAL_LOCKS=0")
	out, err := cmd.Output()
	if err != nil {
		return ""
	}
	return strings.TrimSpace(string(out))
}

func extraURL(dir, key, remote string) string {
	if raw := value(dir, "config", "--local", "--get", "antigem."+key+"Url"); raw != "" {
		// --get-url expands insteadOf locally, just like remote get-url.
		// Show and bind the actual endpoint before asking to read it.
		return value(dir, "ls-remote", "--get-url", "--", raw)
	}
	return value(dir, "remote", "get-url", "--", remote)
}

func comparisonSources(dir string) [2]string {
	return [2]string{extraURL(dir, "original", "upstream"), extraURL(dir, "mirror", "gitea")}
}

func cachedSite(dir, remote, branch, base string) Site {
	ref := func(name string) string {
		if name == "" || remote == "" {
			return ""
		}
		return value(dir, "show-ref", "--verify", "--hash", "refs/remotes/"+remote+"/"+name)
	}
	return Site{State: "cached", Active: ref(branch), Base: ref(base)}
}

// A first pass never contacts a server. A second request with the returned
// review checks the same endpoints, without fetching or writing any refs.
func overviewPlan(dir string) (*Overview, [3]string) {
	sources := comparisonSources(dir)
	info, raw := pushTarget(dir, sources)
	var urls [3]string
	result := &Overview{Push: info, Local: Site{State: "local", Active: value(dir, "rev-parse", "--verify", "HEAD")}}
	base := value(dir, "symbolic-ref", "--quiet", "refs/remotes/"+info.Remote+"/HEAD")
	prefix := "refs/remotes/" + info.Remote + "/"
	if strings.HasPrefix(base, prefix) {
		result.BaseBranch = strings.TrimPrefix(base, prefix)
		result.Local.Base = value(dir, "show-ref", "--verify", "--hash", "refs/heads/"+result.BaseBranch)
	}
	if len(info.Destinations) == 1 {
		urls[0] = raw
		if raw == value(dir, "remote", "get-url", "--", info.Remote) {
			result.Fork = cachedSite(dir, info.Remote, info.TargetBranch, result.BaseBranch)
		}
	} else if len(info.Destinations) > 1 {
		result.Fork.State = "multiple"
	}
	urls[1], urls[2] = sources[0], sources[1]
	for i, site := range []*Site{&result.Fork, &result.Original, &result.Mirror} {
		if urls[i] == "" {
			if site.State == "" {
				site.State = "unset"
			}
			continue
		}
		site.URL, _ = pushLabel(urls[i])
		if site.State == "" {
			site.State = "unchecked"
		}
		if site.URL == "" || !(strings.HasPrefix(site.URL, "ssh://") || strings.HasPrefix(site.URL, "https://")) {
			site.State = "unsupported"
		}
	}
	sum := sha256.Sum256([]byte(strings.Join([]string{dir, info.Review, result.Local.Active, result.BaseBranch, result.Local.Base, urls[0], urls[1], urls[2]}, "\x00")))
	result.Review = hex.EncodeToString(sum[:])
	return result, urls
}

func GetOverview(ctx context.Context, dir, review string) (*Overview, error) {
	return getOverview(ctx, dir, review, readSite)
}

type siteReader func(context.Context, string, string, string, string, *models.GitPushInfo) Site

func getOverview(ctx context.Context, dir, review string, read siteReader) (*Overview, error) {
	dir, err := cleanDir(dir)
	if err != nil || value(dir, "rev-parse", "--git-dir") == "" {
		return nil, errors.New("not a repository")
	}
	r, urls := overviewPlan(dir)
	if review != "" {
		if review != r.Review {
			return nil, ErrOverviewChanged
		}
		ctx, cancel := context.WithTimeout(ctx, 12*time.Second)
		defer cancel()
		var wg sync.WaitGroup
		for i, s := range []*Site{&r.Fork, &r.Original, &r.Mirror} {
			if s.State != "cached" && s.State != "unchecked" {
				continue
			}
			wg.Go(func() {
				branch := r.Push.TargetBranch
				if s == &r.Original {
					branch = "" // The source only needs its base branch.
				}
				live := read(ctx, dir, urls[i], branch, r.BaseBranch, r.Push)
				live.URL = s.URL
				*s = live
			})
		}
		wg.Wait()
		after, _ := overviewPlan(dir)
		if after.Review != r.Review {
			return nil, ErrOverviewChanged
		}
		if current := r.Fork.defaultBranch; current != "" && current != r.BaseBranch {
			// origin/HEAD can be absent or stale. We requested the old branch
			// and HEAD. A different HEAD at a peer says nothing about whether
			// it has the new branch, so don't claim that branch is missing.
			r.BaseBranch = current
			r.Local.Base = value(dir, "show-ref", "--verify", "--hash", "refs/heads/"+current)
			for _, site := range []*Site{&r.Fork, &r.Original, &r.Mirror} {
				if site.State != "live" {
					continue
				}
				switch {
				case site.defaultBranch == current:
					site.Base = site.defaultTip
				case r.Push.TargetBranch == current && site != &r.Original:
					site.Base = site.Active
				default:
					site.Base, site.BaseUnknown = "", true
				}
			}
		}
	}
	r.Compare = map[string]Distance{
		"active":     compareRefs(dir, r.Local.Active, r.Fork.Active),
		"mirror":     compareRefs(dir, r.Mirror.Active, r.Fork.Active),
		"original":   compareRefs(dir, r.Fork.Base, r.Original.Base),
		"included":   compareRefs(dir, r.Local.Active, r.Original.Base),
		"base":       compareRefs(dir, r.Local.Base, r.Fork.Base),
		"mirrorBase": compareRefs(dir, r.Mirror.Base, r.Fork.Base),
	}
	return r, nil
}

var objectID = regexp.MustCompile(`^([a-f0-9]{40}|[a-f0-9]{64})$`)

func compareRefs(dir, local, source string) Distance {
	if !objectID.MatchString(local) || !objectID.MatchString(source) {
		return Distance{State: "unknown"}
	}
	if local == source {
		return Distance{State: "equal"}
	}
	// Missing objects are normal after a read-only check. Never claim a
	// direction or exact count if local history is incomplete.
	unknown := Distance{State: "different"}
	if value(dir, "rev-parse", "--is-shallow-repository") != "false" {
		return unknown
	}
	counts := strings.Fields(value(dir, "rev-list", "--left-right", "--count", local+"..."+source, "--"))
	if len(counts) != 2 {
		return unknown
	}
	a, e1 := strconv.Atoi(counts[0])
	b, e2 := strconv.Atoi(counts[1])
	if e1 != nil || e2 != nil {
		return unknown
	}
	d := Distance{State: "known", Ahead: a, Behind: b}
	if b > 0 {
		if subjects := value(dir, "log", "--no-show-signature", "--no-decorate", "--format=%s", "-3", local+".."+source, "--"); subjects != "" {
			for _, subject := range strings.Split(subjects, "\n") {
				chars := []rune(subject)
				if len(chars) > 140 {
					subject = string(chars[:140]) + "…"
				}
				d.Subjects = append(d.Subjects, subject)
			}
		}
	}
	return d
}

func readSite(ctx context.Context, dir, raw, branch, base string, info *models.GitPushInfo) Site {
	// Refuse a second URL rewrite, including one introduced after review.
	if value(dir, "ls-remote", "--get-url", "--", raw) != raw {
		return Site{State: "unsupported"}
	}
	_, ssh := pushLabel(raw)
	if ssh && info.CustomSSH {
		return Site{State: "custom"}
	}
	args := []string{"-c", "credential.interactive=false", "ls-remote", "--symref", "--", raw, "HEAD"}
	for _, name := range []string{branch, base} {
		if name != "" {
			args = append(args, "refs/heads/"+name)
		}
	}
	cmd := exec.CommandContext(ctx, getGitBinary(), args...)
	cmd.Dir = dir
	cmd.Env = append(getEnv(), "GIT_TERMINAL_PROMPT=0", "GIT_ALLOW_PROTOCOL=https:ssh", "LC_ALL=C")
	if ssh {
		cmd.Env = append(cmd.Env, "GIT_SSH_COMMAND=ssh -v -o BatchMode=yes -o StrictHostKeyChecking=yes -o UpdateHostKeys=no -o ConnectTimeout=8")
		if info.LinkActive {
			cmd.Env = append(cmd.Env, "SSH_AUTH_SOCK="+info.LinkSocket)
		}
	}
	cmd.WaitDelay = time.Second
	var log strings.Builder
	cmd.Stderr = &log
	out, err := cmd.Output()
	r := Site{State: "live"}
	if ssh {
		sshDetails(&r, log.String())
	}
	if err != nil {
		switch msg := strings.ToLower(log.String()); {
		case ctx.Err() != nil || strings.Contains(msg, "timed out"):
			r.State = "timeout"
		case strings.Contains(msg, "permission denied (publickey"):
			r.State = "ssh"
		case strings.Contains(msg, "host key verification failed"):
			r.State = "hostKey"
		case strings.Contains(msg, "could not resolve") || strings.Contains(msg, "connection refused"):
			r.State = "network"
		default:
			r.State = "failed"
		}
		return r
	}
	for _, line := range strings.Split(string(out), "\n") {
		h, ref, ok := strings.Cut(line, "\t")
		if !ok {
			continue
		}
		if ref == "HEAD" && strings.HasPrefix(h, "ref: refs/heads/") {
			r.defaultBranch = strings.TrimPrefix(h, "ref: refs/heads/")
		}
		if !objectID.MatchString(h) {
			continue
		}
		if ref == "HEAD" {
			r.defaultTip = h
		}
		if ref == "refs/heads/"+branch {
			r.Active = h
		}
		if ref == "refs/heads/"+base {
			r.Base = h
		}
	}
	return r
}

var keyName = regexp.MustCompile(`^[A-Za-z0-9._-]{1,100}$`)

func sshDetails(site *Site, log string) {
	for _, line := range strings.Split(log, "\n") {
		const accepted = "debug1: Server accepts key: "
		const offered = "debug1: Offering public key: "
		if !strings.HasPrefix(line, accepted) && !strings.HasPrefix(line, offered) {
			continue
		}
		site.Recognized = strings.HasPrefix(line, accepted)
		fields := strings.Fields(strings.TrimPrefix(strings.TrimPrefix(line, accepted), offered))
		site.Key = ""
		site.ViaAgent = false
		if len(fields) < 2 {
			continue
		}
		// Only expose a simple filename under the current user's SSH directory.
		home, _ := os.UserHomeDir()
		if file, ok := strings.CutPrefix(fields[0], home+"/.ssh/"); ok && keyName.MatchString(file) {
			site.Key = "~/.ssh/" + file
		}
		site.ViaAgent = fields[len(fields)-1] == "agent"
	}
}
