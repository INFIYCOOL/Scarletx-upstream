package main

import (
	"bytes"
	"crypto/sha256"
	"encoding/binary"
	"fmt"
	"os"
	"syscall"

	"golang.org/x/sys/unix"
)

// One private snapshot per installation. The sparse raw image is followed by
// its 32-byte checksum. No loop mount, guest executable or traversal of shares.
const backupName = "/.antigem-rootfs.v1"
const chunk = 64 * 1024

// The checksum is independent of the filesystem's allocation granularity.
// Hash each nonzero logical chunk with its absolute offset. Holes and written
// zeroes have identical semantics. Refuse filesystems without SEEK_DATA.
func transfer(src, dst *os.File, size int64, identity string) ([]byte, error) {
	if size <= 0 || size%4096 != 0 {
		return nil, damaged
	}
	sum := sha256.New()
	fmt.Fprintf(sum, "AntiGem image v1\n%s\n%d\n", identity, size)
	buf, zeros := make([]byte, chunk), make([]byte, chunk)
	if dst != nil {
		if err := dst.Truncate(size); err != nil {
			return nil, err
		}
	}
	var offset [8]byte
	for pos := int64(0); pos < size; {
		data, err := unix.Seek(int(src.Fd()), pos, unix.SEEK_DATA)
		if err == unix.ENXIO {
			break
		}
		if err != nil || data < pos {
			return nil, unsupported
		}
		if data >= size {
			break
		}
		end, err := unix.Seek(int(src.Fd()), data, unix.SEEK_HOLE)
		if err != nil || end <= data {
			return nil, unsupported
		}
		for pos = data / chunk * chunk; pos < end && pos < size; pos += chunk {
			b := buf[:min(int64(chunk), size-pos)]
			if _, err = src.ReadAt(b, pos); err != nil {
				return nil, err
			}
			if bytes.Equal(b, zeros[:len(b)]) {
				continue
			}
			binary.LittleEndian.PutUint64(offset[:], uint64(pos))
			sum.Write(offset[:])
			sum.Write(b)
			if dst != nil {
				if _, err = dst.WriteAt(b, pos); err != nil {
					return nil, err
				}
			}
		}
	}
	return sum.Sum(nil), nil
}

func (g *guest) imageAction() error {
	image, backup := g.dir+"/rootfs.img", g.dir+backupName
	exists := g.state.Saved > 0
	if (exists || g.Action != "backup") && g.Confirm != g.Name {
		return invalid
	}
	src, dst := image, backup
	switch g.Action {
	case "discard":
		if !exists {
			return changed
		}
		if err := g.unchanged(); err != nil {
			return err
		}
		return os.Remove(backup)
	case "restore":
		if !exists {
			return changed
		}
		src, dst = backup, image
	case "backup":
	default:
		return invalid
	}
	from, err := regular(src)
	if err != nil {
		return err
	}
	size := g.state.Image
	if (src == backup && from.Size() != size+sha256.Size) || (src == image && from.Size() != size) {
		return damaged
	}
	if from.Sys().(*syscall.Stat_t).Blocks*512+256*mib > g.state.Free {
		return space
	}
	in, err := os.Open(src)
	if err != nil {
		return err
	}
	defer in.Close()
	// Reject a missing ext4 superblock even before creating a staging file.
	var magic [2]byte
	if _, e := in.ReadAt(magic[:], 1080); e != nil || magic != [2]byte{0x53, 0xef} {
		return damaged
	}
	out, err := os.CreateTemp(g.dir, ".snapshot-")
	if err != nil {
		return err
	}
	defer os.Remove(out.Name())
	defer out.Close()
	hash, err := transfer(in, out, size, g.identity)
	if err != nil {
		return err
	}
	if src == backup {
		want := make([]byte, sha256.Size)
		if _, e := in.ReadAt(want, size); e != nil || !bytes.Equal(hash, want) {
			return damaged
		}
	} else if _, err = out.WriteAt(hash, size); err != nil {
		return err
	}
	if err = out.Sync(); err != nil {
		return err
	}
	verify, err := transfer(out, nil, size, g.identity)
	if err != nil {
		return err
	}
	if !bytes.Equal(verify, hash) {
		return damaged
	}
	if dst == backup {
		tail := make([]byte, sha256.Size)
		if _, e := out.ReadAt(tail, size); e != nil || !bytes.Equal(tail, hash) {
			return damaged
		}
	}
	if err = g.unchanged(); err != nil {
		return err
	}
	return os.Rename(out.Name(), dst)
}
