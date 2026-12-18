package git

import (
	"crypto/sha256"
	"encoding/hex"
	"fmt"
	"net/url"
	"os"
	"path/filepath"
	"regexp"
	"runtime"
	"strings"

	"gemini-server/pkg/models"
)

var remoteName = regexp.MustCompile(`^[A-Za-z0-9_][A-Za-z0-9_./-]*$`)
var scpURL = regexp.MustCompile(`^(?:[^/:@\s]+@)?([A-Za-z0-9_.-]+):([^?#\s]+)`)

// Describe Git's configured destination without sending a network request or reading any SSH key.
func pushInfo(dir string) *models.GitPushInfo {
	info, _ := pushTarget(dir, comparisonSources(dir))
	return info
}

// Keep credentials confined to Git. Only GitPushInfo may be serialized.
func pushTarget(dir string, sources [2]string) (*models.GitPushInfo, string) {
	info := &models.GitPushInfo{Destinations: []string{}}
	branch, err := runGitCmd(dir, "symbolic-ref", "--short", "HEAD")
	if err != nil {
		return info, ""
	}
	info.Branch = strings.TrimSpace(branch)
	for _, key := range []string{"branch." + info.Branch + ".pushRemote", "remote.pushDefault", "branch." + info.Branch + ".remote"} {
		if v, err := runGitCmd(dir, "config", "--get", key); err == nil && strings.TrimSpace(v) != "" {
			info.Remote = strings.TrimSpace(v)
			break
		}
	}
	if info.Remote == "" {
		names, _ := runGitCmd(dir, "remote")
		info.Remote = "origin"
		if list := strings.Fields(names); len(list) == 1 {
			info.Remote = list[0]
		}
	}
	if !remoteName.MatchString(info.Remote) {
		info.Remote = ""
		return info, ""
	}
	raw, err := runGitCmd(dir, "remote", "get-url", "--push", "--all", "--", info.Remote)
	if err != nil || strings.TrimSpace(raw) == "" {
		return info, ""
	}
	for _, value := range strings.Split(strings.TrimSpace(raw), "\n") {
		label, ssh := pushLabel(strings.TrimSpace(value))
		if label == "" {
			return info, ""
		}
		info.Destinations = append(info.Destinations, label)
		info.SSH = info.SSH || ssh
	}
	if info.SSH || isSSH(sources[0]) || isSSH(sources[1]) {
		if socket, err := os.Stat(os.Getenv("SSH_AUTH_SOCK")); err == nil {
			info.AgentSocket = socket.Mode()&os.ModeSocket != 0
		}
		if home, err := os.UserHomeDir(); err == nil {
			if config, err := os.Stat(filepath.Join(home, ".ssh", "config")); err == nil {
				info.SSHConfig = config.Mode().IsRegular()
			}
		}
		_, err := runGitCmd(dir, "config", "--get", "core.sshCommand")
		info.CustomSSH = err == nil || os.Getenv("GIT_SSH_COMMAND") != "" || os.Getenv("GIT_SSH") != "" || os.Getenv("GIT_SSH_VARIANT") != ""
		if !info.CustomSSH && !info.AgentSocket {
			inspectAgentLink(info, dir, raw, sources[0], sources[1])
		}
	}
	// A change to the destination ref must also invalidate the confirmation,
	// even if the repository URL and local branch stayed the same.
	rules, _ := runGitCmd(dir, "config", "--get-regexp", `^(push\.(default|followtags)|branch\..*\.(remote|merge)|remote\..*\.(push|mirror))$`)
	info.TargetBranch = destinationBranch(info.Branch, info.Remote, rules)
	head, _ := runGitCmd(dir, "rev-parse", "--verify", "HEAD")
	hash := sha256.Sum256([]byte(strings.Join([]string{dir, info.Branch, info.Remote, raw, head, rules, info.AgentLink, info.LinkSocket}, "\x00")))
	info.Review = hex.EncodeToString(hash[:])
	return info, strings.TrimSpace(raw)
}

func isSSH(raw string) bool {
	_, ssh := pushLabel(raw)
	return ssh
}

// Only a user-created link under this account's ~/.ssh is eligible. Bind
// its name to the project and endpoints, never scan for other agents.
func inspectAgentLink(info *models.GitPushInfo, dir, push, original, mirror string) {
	home, err := os.UserHomeDir()
	if err != nil || home == "" || runtime.GOOS == "windows" {
		return
	}
	root, err := filepath.Abs(dir)
	if err != nil {
		return
	}
	sum := sha256.Sum256([]byte(strings.Join([]string{root, push, original, mirror}, "\x00")))
	info.AgentLink = "antigem-" + hex.EncodeToString(sum[:10])
	socket, err := os.Readlink(filepath.Join(home, ".ssh", info.AgentLink))
	if err != nil {
		return
	}
	info.LinkPresent = true
	if !filepath.IsAbs(socket) {
		return
	}
	if stat, err := os.Lstat(socket); err == nil && stat.Mode()&os.ModeSocket != 0 {
		info.LinkActive = true
		info.LinkSocket = socket
	}
}

// Resolve the common single-branch cases. Never guess a branch for a
// wildcard refspec, matching push, mirror, or incompatible upstream.
func destinationBranch(branch, remote, rules string) string {
	var mode, upstream, merge string
	for _, line := range strings.Split(rules, "\n") {
		key, value, _ := strings.Cut(line, " ")
		switch key {
		case "remote." + remote + ".push":
			return ""
		case "remote." + remote + ".mirror", "push.followtags":
			if !strings.EqualFold(value, "false") {
				return ""
			}
		case "push.default":
			mode = strings.ToLower(value)
		case "branch." + branch + ".remote":
			upstream = value
		case "branch." + branch + ".merge":
			if merge != "" || !strings.HasPrefix(value, "refs/heads/") {
				return ""
			}
			merge = strings.TrimPrefix(value, "refs/heads/")
		}
	}
	switch mode {
	case "current":
		return branch
	case "", "simple":
		if upstream == remote && merge != "" && merge != branch {
			return ""
		}
		return branch
	case "upstream", "tracking":
		if upstream == remote && merge != "" {
			return merge
		}
		if upstream == "" && merge == "" {
			return branch
		}
	}
	return ""
}

// Show only scheme, host and repository. Omit credentials, query strings, fragments and remote helpers.
func pushLabel(value string) (string, bool) {
	if strings.ContainsAny(value, "\r\n\t") || strings.Contains(value, "::") && !strings.Contains(value, "://") {
		return "", false
	}
	if strings.Contains(value, "://") {
		u, err := url.Parse(value)
		if err != nil || u.Host == "" {
			return "", false
		}
		switch u.Scheme {
		case "ssh", "git+ssh", "ssh+git", "https", "http", "git":
			return u.Scheme + "://" + u.Host + u.EscapedPath(), strings.Contains(u.Scheme, "ssh")
		}
		return "", false
	}
	if m := scpURL.FindStringSubmatch(value); len(m) == 3 && len(m[1]) > 1 {
		return "ssh://" + m[1] + "/" + strings.TrimPrefix(m[2], "/"), true
	}
	if filepath.IsAbs(value) || strings.HasPrefix(value, "./") || strings.HasPrefix(value, "../") {
		return filepath.Clean(value), false
	}
	return "", false
}

func PushReviewed(dir, review string) (string, error) {
	current := pushInfo(dir)
	if review != "" && review != current.Review {
		return "", fmt.Errorf("Git push target or HEAD changed. Review the destination again.")
	}
	socket := ""
	if review != "" && current.SSH {
		socket = current.LinkSocket
	}
	out, err := runGitWithSocket(dir, socket, "push")
	if err != nil && current.Review != "" {
		message := strings.ToLower(err.Error())
		if strings.Contains(message, "--set-upstream") || strings.Contains(message, "no upstream branch") {
			if pushInfo(dir).Review != current.Review {
				return "", fmt.Errorf("Git push target or HEAD changed. Review the destination again.")
			}
			return runGitWithSocket(dir, socket, "push", "--set-upstream", current.Remote, current.Branch)
		}
	}
	return out, err
}
