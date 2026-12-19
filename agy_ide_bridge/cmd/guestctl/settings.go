package main

import (
	"fmt"
	"net/netip"
	"os"
	"path/filepath"
	"regexp"
	"strconv"
	"strings"
)

type options struct {
	Hostname  string   `json:"hostname"`
	DNS       string   `json:"dns"`
	MemoryMiB int64    `json:"memoryMiB"`
	Shares    []string `json:"shares"`
}

const mib = 1024 * 1024

var hostname = regexp.MustCompile("^[a-zA-Z0-9]([a-zA-Z0-9-]{0,61}[a-zA-Z0-9])?$")
var folders = []string{"sdcard", "Download", "Documents", "DCIM", "Pictures", "Music", "Movies"}

// Only canonical, existing Android folders. Never accept a bind string from UI.
func bind(folder string) string {
	if folder == "sdcard" {
		return android + ":/sdcard:ro"
	}
	return android + "/" + folder + ":/mnt/" + folder + ":ro"
}

func available(folder string) bool {
	path := strings.SplitN(bind(folder), ":", 2)[0]
	resolved, e := filepath.EvalSymlinks(path)
	fi, err := os.Lstat(path)
	return e == nil && resolved == path && err == nil && fi.IsDir()
}

func (g *guest) parse(share string) error {
	p := strings.Split(strings.TrimSuffix(share, "\n"), "\n")
	if len(p) != 3 || !strings.HasPrefix(p[0], "/data/") || filepath.Clean(p[0]) != p[0] ||
		!strings.HasSuffix(p[0], "/projects") || strings.ContainsAny(p[0], ":, \t") || (p[2] != "0" && p[2] != "1") {
		return invalid
	}
	if uid, err := strconv.Atoi(p[1]); err != nil || uid <= 0 {
		return invalid
	}
	fields := map[string]string{}
	for _, line := range strings.Split(g.raw, "\n") {
		if len(line) > 2000 {
			return invalid
		}
		if strings.TrimSpace(line) == "" || strings.HasPrefix(line, "#") {
			continue
		}
		k, v, ok := strings.Cut(line, "=")
		if _, dup := fields[k]; dup || !ok || k == "" || strings.TrimSpace(k) != k {
			return invalid
		}
		fields[k] = v
	}
	if fields["name"] != g.Name || fields["unprivileged"] != p[2] || fields["net_mode"] != "nat" ||
		fields["enable_android_storage"] != "0" || fields["run_at_boot"] != "0" {
		return unsupported
	}
	switch fields["rootfs_path"] {
	case g.dir + "/rootfs.img":
		g.state.Image = 1
	case g.dir + "/rootfs":
		if fi, e := os.Lstat(g.dir + "/rootfs"); e != nil || !fi.IsDir() {
			return invalid
		}
	default:
		return invalid
	}
	g.state.Isolated = p[2] == "1"
	o := options{Hostname: fields["hostname"], DNS: fields["dns_servers"], Shares: []string{}}
	if v := fields["memory_limit"]; v != "" {
		n, e := strconv.ParseInt(v, 10, 64)
		if e != nil || n < 0 || n%mib != 0 {
			return unsupported
		}
		o.MemoryMiB = n / mib
	}
	login, _, _ := strings.Cut(g.Profile, "-")
	required := p[0] + ":/home/" + login + "/projects"
	suffix := ""
	if g.state.Isolated {
		suffix = ":owner=1000"
	}
	for _, entry := range strings.Split(fields["bind_mounts"], ",") {
		if entry == required+suffix || entry == required+":rw"+suffix {
			if g.project != "" {
				return invalid
			}
			g.project = entry
			continue
		}
		found := false
		for _, folder := range folders {
			if entry == bind(folder) {
				o.Shares = append(o.Shares, folder)
				found = true
				break
			}
		}
		if !found {
			return unsupported
		}
	}
	if g.project == "" {
		return invalid
	}
	g.state.Settings = o
	return nil
}

func (g *guest) render() (string, error) {
	o := g.Settings
	if !hostname.MatchString(o.Hostname) {
		return "", invalid
	}
	if o.MemoryMiB != g.state.Settings.MemoryMiB && o.MemoryMiB != 0 && (!g.state.HasMemory || o.MemoryMiB < 256 || o.MemoryMiB > 65536) {
		return "", invalid
	}
	if o.DNS != "" {
		servers := strings.Split(o.DNS, ",")
		if len(servers) > 3 {
			return "", invalid
		}
		for _, s := range servers {
			ip, err := netip.ParseAddr(s)
			if err != nil || !ip.Is4() || ip.IsUnspecified() || ip.IsMulticast() {
				return "", invalid
			}
		}
	}
	mounts := []string{g.project}
	seen := map[string]bool{}
	for _, folder := range o.Shares {
		if seen[folder] {
			return "", invalid
		}
		found := false
		for _, f := range folders {
			if f == folder {
				found = true
			}
		}
		if !found || !available(folder) {
			return "", invalid
		}
		seen[folder] = true
		mounts = append(mounts, bind(folder))
	}
	if seen["sdcard"] && len(o.Shares) > 1 {
		return "", invalid
	}
	// Reproduce unrelated fields byte-for-byte, including comments and unknown keys.
	var b strings.Builder
	for _, line := range strings.Split(strings.TrimSuffix(g.raw, "\n"), "\n") {
		k, _, _ := strings.Cut(line, "=")
		switch k {
		case "hostname", "dns_servers", "memory_limit", "bind_mounts":
			continue
		}
		fmt.Fprintln(&b, line)
	}
	fmt.Fprintln(&b, "hostname="+o.Hostname)
	if o.DNS != "" {
		fmt.Fprintln(&b, "dns_servers="+o.DNS)
	}
	if o.MemoryMiB != 0 {
		fmt.Fprintf(&b, "memory_limit=%d\n", o.MemoryMiB*mib)
	}
	line := "bind_mounts=" + strings.Join(mounts, ",")
	if len(line) > 2000 {
		return "", invalid
	}
	fmt.Fprintln(&b, line)
	return b.String(), nil
}

func (g *guest) save() error {
	content, err := g.render()
	if err != nil {
		return err
	}
	tmp, err := os.CreateTemp(g.dir, ".config-")
	if err != nil {
		return err
	}
	defer os.Remove(tmp.Name())
	defer tmp.Close()
	if _, err = tmp.WriteString(content); err != nil {
		return err
	}
	if err = tmp.Sync(); err != nil {
		return err
	}
	if err = g.unchanged(); err != nil {
		return err
	}
	return os.Rename(tmp.Name(), g.dir+"/container.config")
}
