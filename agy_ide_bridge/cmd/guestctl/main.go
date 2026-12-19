// Command guestctl is a one-shot, local Android root helper for the bundled
// engine. It has no listener and accepts no executable, image or host path.
package main

import (
	"crypto/sha256"
	"encoding/json"
	"errors"
	"fmt"
	"os"
	"os/exec"
	"path/filepath"
	"regexp"
	"strconv"
	"strings"
	"syscall"

	"golang.org/x/sys/unix"
)

const base = "/data/local/antigem/droidspaces"
const engine = base + "/bin/droidspaces"
const android = "/storage/emulated/0"

var (
	invalid     = errors.New("invalid")
	changed     = errors.New("changed")
	busy        = errors.New("busy")
	damaged     = errors.New("damaged")
	space       = errors.New("space")
	unsupported = errors.New("unsupported")
	nameRE      = regexp.MustCompile("^[a-z]([a-z0-9-]{0,30}[a-z0-9])?$")
	profileRE   = regexp.MustCompile("^(ubuntu-(22|24|26)\\.04|debian-1[23])$")
)

type request struct {
	Name     string  `json:"name"`
	Profile  string  `json:"profile"`
	PID      int     `json:"pid"`
	Action   string  `json:"action"`
	Revision string  `json:"revision"`
	Confirm  string  `json:"confirm"`
	Settings options `json:"settings"`
}

type report struct {
	Revision  string   `json:"revision"`
	Settings  options  `json:"settings"`
	HasMemory bool     `json:"hasMemory"`
	Available []string `json:"available"`
	Isolated  bool     `json:"isolated"`
	Image     int64    `json:"image"`
	Allocated int64    `json:"allocated"`
	Free      int64    `json:"free"`
	Backup    int64    `json:"backup"`
	Saved     int64    `json:"saved"`
}

func main() {
	unix.Umask(0077)
	err := run()
	if err != nil {
		code := "failed"
		for _, e := range []error{invalid, changed, busy, damaged, space, unsupported} {
			if errors.Is(err, e) {
				code = e.Error()
			}
		}
		if errors.Is(err, unix.ENOSPC) {
			code = "space"
		}
		// Never send config contents, diagnostics or command arguments to the app log.
		_ = json.NewEncoder(os.Stdout).Encode(map[string]string{"error": code})
	}
}

func privateDir(path string) bool {
	fi, err := os.Lstat(path)
	return err == nil && fi.IsDir() && fi.Mode().Perm()&0022 == 0 && fi.Sys().(*syscall.Stat_t).Uid == 0
}

func regular(path string) (os.FileInfo, error) {
	fi, err := os.Lstat(path)
	if err != nil {
		return nil, err
	}
	st := fi.Sys().(*syscall.Stat_t)
	if !fi.Mode().IsRegular() || fi.Mode().Perm()&0022 != 0 || st.Uid != 0 || st.Nlink != 1 {
		return nil, invalid
	}
	return fi, nil
}

func read(path string) (string, error) {
	fi, err := regular(path)
	if err != nil || fi.Size() > 65536 {
		return "", invalid
	}
	b, err := os.ReadFile(path)
	if err != nil || strings.ContainsAny(string(b), "\x00\r") {
		return "", invalid
	}
	return string(b), nil
}

func signature(fi os.FileInfo) string {
	st := fi.Sys().(*syscall.Stat_t)
	return fmt.Sprintf("%d:%d:%d:%d:%v", st.Dev, st.Ino, fi.Size(), fi.ModTime().UnixNano(), st.Ctim)
}

func digest(data string) string { return fmt.Sprintf("%x", sha256.Sum256([]byte(data))) }

// PID is the identity from the menu, not a hint to find or start a guest.
func checkPID(r request) error {
	out, err := exec.Command(engine, "--name="+r.Name, "pid").Output()
	pid := strings.TrimSpace(string(out))
	if r.PID == 0 {
		var e *exec.ExitError
		if !errors.As(err, &e) || e.ExitCode() != 1 || pid != "NONE" {
			return busy
		}
	} else if r.PID < 2 || err != nil || pid != strconv.Itoa(r.PID) {
		return changed
	}
	return nil
}

func offline(dir string) error {
	mounts, err := os.ReadFile("/proc/self/mountinfo")
	if err != nil || strings.Contains(string(mounts), " "+dir+"/") {
		return busy
	}
	loops, err := os.ReadDir("/sys/block")
	if err != nil {
		return err
	}
	for _, l := range loops {
		if !strings.HasPrefix(l.Name(), "loop") {
			continue
		}
		path := "/sys/block/" + l.Name() + "/loop/backing_file"
		b, e := os.ReadFile(path)
		if os.IsNotExist(e) {
			continue
		}
		if e != nil || strings.Contains(string(b), dir+"/") {
			return busy
		}
	}
	return nil
}

type guest struct {
	request
	dir, raw, identity, project string
	state                       report
}

func run() error {
	var r request
	if os.Geteuid() != 0 || len(os.Args) != 2 || len(os.Args[1]) > 4096 || json.Unmarshal([]byte(os.Args[1]), &r) != nil ||
		!nameRE.MatchString(r.Name) || !profileRE.MatchString(r.Profile) {
		return invalid
	}
	dir := base + "/Containers/" + r.Name
	for _, p := range []string{filepath.Dir(base), base, base + "/Containers", dir} {
		if !privateDir(p) {
			return invalid
		}
	}
	marker, err := read(base + "/.antigem-engine")
	if err != nil || strings.TrimSpace(marker) != "antigem-v1" {
		return invalid
	}
	lock, err := os.Open(dir)
	if err != nil {
		return err
	}
	defer lock.Close()
	if unix.Flock(int(lock.Fd()), unix.LOCK_EX|unix.LOCK_NB) != nil {
		return busy
	}
	g := guest{request: r, dir: dir}
	if err = checkPID(r); err != nil {
		return err
	}
	if err = g.load(); err != nil {
		return err
	}
	if r.Action == "inspect" {
		return json.NewEncoder(os.Stdout).Encode(g.state)
	}
	if r.PID != 0 {
		return busy
	}
	if r.Revision != g.state.Revision {
		return changed
	}
	if err = offline(dir); err != nil {
		return err
	}
	if _, err = os.Stat("/system/bin/flock"); err != nil {
		return unsupported
	}
	if r.Action == "save" {
		if err = g.save(); err != nil {
			return err
		}
	} else {
		if g.state.Image == 0 {
			return unsupported
		}
		if err = g.imageAction(); err != nil {
			return err
		}
	}
	if err = lock.Sync(); err != nil {
		return err
	}
	return json.NewEncoder(os.Stdout).Encode(map[string]bool{"ok": true})
}

func (g *guest) load() error {
	profile, err := read(g.dir + "/.antigem-system")
	if err != nil {
		if _, e := os.Lstat(g.dir + "/.antigem-system"); !os.IsNotExist(e) || g.Name != "ubuntu-2404" || g.Profile != "ubuntu-24.04" {
			return invalid
		}
	} else if profile != g.Profile+"\n" {
		return changed
	}
	share, err := read(g.dir + "/.antigem-projects")
	if err != nil {
		return err
	}
	g.identity = g.Name + "\n" + g.Profile + "\n" + share
	g.raw, err = read(g.dir + "/container.config")
	if err != nil {
		return err
	}
	if err = g.parse(share); err != nil {
		return err
	}
	var disk unix.Statfs_t
	if err = unix.Statfs(g.dir, &disk); err != nil {
		return err
	}
	g.state.Free = int64(disk.Bavail) * int64(disk.Bsize)
	key := g.identity + g.raw
	if g.state.Image != 0 {
		fi, e := regular(g.dir + "/rootfs.img")
		if e != nil || fi.Size() <= 0 {
			return invalid
		}
		g.state.Image = fi.Size()
		g.state.Allocated = fi.Sys().(*syscall.Stat_t).Blocks * 512
		key += signature(fi)
		if fi, e = regular(g.dir + backupName); e == nil {
			key += signature(fi)
			g.state.Saved = fi.ModTime().Unix()
			g.state.Backup = fi.Sys().(*syscall.Stat_t).Blocks * 512
		} else if !os.IsNotExist(e) {
			return invalid
		}
	}
	g.state.Revision = digest(key)
	g.state.Available = []string{}
	for _, folder := range folders {
		if available(folder) {
			g.state.Available = append(g.state.Available, folder)
		}
	}
	if out, e := exec.Command(engine, "--json", "check").Output(); e == nil {
		var caps struct {
			Memory int `json:"memory_limit"`
		}
		g.state.HasMemory = json.Unmarshal(out, &caps) == nil && caps.Memory == 1
	}
	return nil
}

// Repeat the state checks after long copies and immediately before publication.
func (g *guest) unchanged() error {
	if err := checkPID(g.request); err != nil {
		return err
	}
	if err := offline(g.dir); err != nil {
		return err
	}
	fresh := guest{request: g.request, dir: g.dir}
	if e := fresh.load(); e != nil || fresh.state.Revision != g.Revision {
		return changed
	}
	return nil
}
