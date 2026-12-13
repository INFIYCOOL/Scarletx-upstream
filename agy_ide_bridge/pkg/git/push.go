package git

import (
	"crypto/sha256"
	"encoding/hex"
	"fmt"
	"net/url"
	"os"
	"path/filepath"
	"regexp"
	"strings"

	"gemini-server/pkg/models"
)

var remoteName = regexp.MustCompile(`^[A-Za-z0-9_][A-Za-z0-9_./-]*$`)
var scpURL = regexp.MustCompile(`^(?:[^/:@\s]+@)?([A-Za-z0-9_.-]+):([^?#\s]+)`)

// Describe Git's configured destination without sending a network request or reading any SSH key.
func pushInfo(dir string) *models.GitPushInfo {
	info := &models.GitPushInfo{Destinations: []string{}}
	branch, err := runGitCmd(dir, "symbolic-ref", "--short", "HEAD")
	if err != nil {
		return info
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
		return info
	}
	raw, err := runGitCmd(dir, "remote", "get-url", "--push", "--all", "--", info.Remote)
	if err != nil || strings.TrimSpace(raw) == "" {
		return info
	}
	for _, value := range strings.Split(strings.TrimSpace(raw), "\n") {
		label, ssh := pushLabel(strings.TrimSpace(value))
		if label == "" {
			return info
		}
		info.Destinations = append(info.Destinations, label)
		info.SSH = info.SSH || ssh
	}
	if info.SSH {
		if socket, err := os.Stat(os.Getenv("SSH_AUTH_SOCK")); err == nil {
			info.AgentSocket = socket.Mode()&os.ModeSocket != 0
		}
		if home, err := os.UserHomeDir(); err == nil {
			if config, err := os.Stat(filepath.Join(home, ".ssh", "config")); err == nil {
				info.SSHConfig = config.Mode().IsRegular()
			}
		}
		_, err := runGitCmd(dir, "config", "--get", "core.sshCommand")
		info.CustomSSH = err == nil || os.Getenv("GIT_SSH_COMMAND") != "" || os.Getenv("GIT_SSH") != ""
	}
	// A changed target, branch or commit invalidates the phone's confirmation.
	head, _ := runGitCmd(dir, "rev-parse", "--verify", "HEAD")
	hash := sha256.Sum256([]byte(strings.Join([]string{dir, info.Branch, info.Remote, raw, head}, "\x00")))
	info.Review = hex.EncodeToString(hash[:])
	return info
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
	out, err := runGitCmd(dir, "push")
	if err != nil && current.Review != "" {
		message := strings.ToLower(err.Error())
		if strings.Contains(message, "--set-upstream") || strings.Contains(message, "no upstream branch") {
			if pushInfo(dir).Review != current.Review {
				return "", fmt.Errorf("Git push target or HEAD changed. Review the destination again.")
			}
			return runGitCmd(dir, "push", "--set-upstream", current.Remote, current.Branch)
		}
	}
	return out, err
}
