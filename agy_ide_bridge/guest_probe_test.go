package main

import (
	"bytes"
	"encoding/json"
	"os"
	"strings"
	"testing"

	"gemini-server/pkg/buildinfo"
)

func TestGuestProbe(t *testing.T) {
	var out bytes.Buffer
	for _, invalid := range []string{"", strings.Repeat("x", 32), strings.Repeat("0", 33)} {
		if guestProbe(strings.NewReader(invalid), &out) == nil || out.Len() != 0 {
			t.Fatal("invalid request must not produce a reply")
		}
	}
	challenge := strings.Repeat("af", 16)
	if err := guestProbe(strings.NewReader(challenge), &out); err != nil {
		t.Fatal(err)
	}
	var result map[string]any
	cwd, err := os.Getwd()
	if err != nil || json.Unmarshal(out.Bytes(), &result) != nil || result["directory"] != cwd ||
		result["uid"] != float64(os.Getuid()) || result["challenge"] != challenge ||
		result["version"] != buildinfo.Version() || len(result) != 4 {
		t.Fatal("unexpected reply", out.String())
	}
}
