package main

import (
	"bytes"
	"os"
	"strings"
	"testing"
)

func sample() (guest, string) {
	return guest{
		request: request{Name: "debian-13", Profile: "debian-13"},
		dir:     "/data/local/antigem/droidspaces/Containers/debian-13",
		raw: `# exact unrelated lines must survive
name=debian-13
hostname=debian-13
net_mode=nat
enable_android_storage=0
run_at_boot=0
unprivileged=1
rootfs_path=/data/local/antigem/droidspaces/Containers/debian-13/rootfs.img
bind_mounts=/data/local/ubuntu/home/ubuntu/projects:/home/debian/projects:rw:owner=1000,/storage/emulated/0:/sdcard:ro
future_option=opaque_123
`,
	}, "/data/local/ubuntu/home/ubuntu/projects\n10459\n1\n"
}

func TestSettingsRoundTrip(t *testing.T) {
	g, marker := sample()
	if err := g.parse(marker); err != nil {
		t.Fatal(err)
	}
	if !g.state.Isolated || len(g.state.Settings.Shares) != 1 || g.state.Settings.Shares[0] != "sdcard" {
		t.Fatal("unexpected share")
	}
	g.Settings = options{Hostname: "qa-guest", DNS: "192.168.1.1,1.1.1.1", MemoryMiB: 1024}
	if _, err := g.render(); err == nil {
		t.Fatal("unsupported memory limit allowed")
	}
	g.state.HasMemory = true
	next, err := g.render()
	if err != nil {
		t.Fatal(err)
	}
	for _, line := range []string{"# exact unrelated lines must survive", "future_option=opaque_123", "hostname=qa-guest",
		"unprivileged=1", "net_mode=nat", "memory_limit=1073741824", "dns_servers=192.168.1.1,1.1.1.1", "bind_mounts=" + g.project} {
		if !strings.Contains(next, line+"\n") {
			t.Fatal("lost", line)
		}
	}
	fresh, _ := sample()
	fresh.raw = strings.Replace(next, ":rw:owner", ":owner", 1)
	if err = fresh.parse(marker); err != nil || fresh.state.Settings.MemoryMiB != 1024 || len(fresh.state.Settings.Shares) != 0 {
		t.Fatal("engine-normalized config", err)
	}
}

func TestRejectMismatches(t *testing.T) {
	for _, change := range [][2]string{{"owner=1000", "owner=1001"}, {":ro", ":rw"}, {"/rootfs.img", "/alternate"}, {"/sdcard", "/etc"},
		{"name=debian", "name=ubuntu"}, {"net_mode=nat", "net_mode=host"}, {"run_at_boot=0", "run_at_boot=1"}, {"hostname=", "hostname=x\nhostname="}} {
		g, marker := sample()
		g.raw = strings.Replace(g.raw, change[0], change[1], 1)
		if g.parse(marker) == nil {
			t.Fatal("accepted", change)
		}
	}
}

func TestRejectInvalidInputs(t *testing.T) {
	g, marker := sample()
	if err := g.parse(marker); err != nil {
		t.Fatal(err)
	}
	g.state.HasMemory = true
	for _, o := range []options{{Hostname: "x\nrun_at_boot=1"}, {Hostname: "-x"}, {Hostname: "ok", DNS: "1.2.3.4,evil"},
		{Hostname: "ok", MemoryMiB: 255}, {Hostname: "ok", MemoryMiB: 65537}, {Hostname: "ok", Shares: []string{"../Download"}},
		{Hostname: "ok", Shares: []string{"/data/adb"}}, {Hostname: "ok", Shares: []string{"Download:/tmp:rw"}}} {
		g.Settings = o
		if _, err := g.render(); err == nil {
			t.Fatal("accepted invalid settings")
		}
	}
}

func TestSparseCopy(t *testing.T) {
	dir := t.TempDir()
	from, err := os.Create(dir + "/in")
	if err != nil {
		t.Fatal(err)
	}
	defer from.Close()
	to, err := os.Create(dir + "/copy")
	if err != nil {
		t.Fatal(err)
	}
	defer to.Close()
	const size = 64*mib + 4096
	if err = from.Truncate(size); err != nil {
		t.Fatal(err)
	}
	for _, off := range []int64{0, chunk - 1, 1024*1024 + 15, size - 2} {
		if _, err = from.WriteAt([]byte("ok"), off); err != nil {
			t.Fatal(err)
		}
	}
	original, err := transfer(from, to, size, "test")
	if err != nil {
		t.Fatal(err)
	}
	if _, err = to.WriteAt(make([]byte, 4096), 8*mib); err != nil {
		t.Fatal(err)
	}
	if _, err = to.WriteAt(original, size); err != nil {
		t.Fatal(err)
	}
	check := func(id string, expected bool) {
		t.Helper()
		got, err := transfer(to, nil, size, id)
		if err != nil || bytes.Equal(got, original) != expected {
			t.Fatal("checksum mismatch", err)
		}
	}
	check("test", true)
	check("wrong", false)
	if _, err = to.WriteAt([]byte("x"), size-1); err != nil {
		t.Fatal(err)
	}
	check("test", false)
	if _, err := transfer(to, nil, 123, "test"); err == nil {
		t.Fatal("truncated image accepted")
	}
}
