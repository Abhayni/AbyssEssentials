package main

import (
	"crypto/sha512"
	"encoding/hex"
	"encoding/json"
	"net/http"
	"net/http/httptest"
	"os"
	"path/filepath"
	"strings"
	"testing"
)

func TestEmbeddedJarMatchesPinnedSHA256AndZipMagic(t *testing.T) {
	if len(embeddedModJar) < 1_000_000 {
		t.Fatalf("embedded JAR unexpectedly small: %d", len(embeddedModJar))
	}
	if embeddedModJar[0] != 'P' || embeddedModJar[1] != 'K' {
		t.Fatalf("embedded JAR missing ZIP PK header")
	}
	if got := sha256Hex(embeddedModJar); got != modSHA256 {
		t.Fatalf("SHA-256 mismatch: got %s want %s", got, modSHA256)
	}
}

func TestParseJavaMajorVersion(t *testing.T) {
	cases := map[string]int{
		`openjdk version "21.0.5" 2024-10-15`: 21,
		`java version "17.0.9" 2023-10-17`:    17,
		`java version "1.8.0_401"`:            8,
		`invalid output`:                      0,
	}
	for in, want := range cases {
		if got := parseJavaMajorVersion(in); got != want {
			t.Errorf("parseJavaMajorVersion(%q) = %d, want %d", in, got, want)
		}
	}
}

func TestInstallModBacksUpOldVersionAndKeepsOtherMods(t *testing.T) {
	mcDir := t.TempDir()
	modsDir := filepath.Join(mcDir, "mods")
	if err := os.MkdirAll(modsDir, 0o755); err != nil {
		t.Fatal(err)
	}
	oldMod := filepath.Join(modsDir, "abyss-essentials-1.21.4-0.0.9.jar")
	otherMod := filepath.Join(modsDir, "sodium-fabric-0.6.0.jar")
	_ = os.WriteFile(oldMod, []byte("old"), 0o644)
	_ = os.WriteFile(otherMod, []byte("sodium"), 0o644)

	backedUp, err := installEmbeddedMod(modsDir, false)
	if err != nil {
		t.Fatal(err)
	}
	if len(backedUp) != 1 || backedUp[0] != "abyss-essentials-1.21.4-0.0.9.jar" {
		t.Fatalf("unexpected backup list: %v", backedUp)
	}
	if _, err := os.Stat(filepath.Join(modsDir, ".abyss-backup", "abyss-essentials-1.21.4-0.0.9.jar")); err != nil {
		t.Fatalf("old mod not moved to backup: %v", err)
	}
	if _, err := os.Stat(otherMod); err != nil {
		t.Fatalf("unrelated mod should remain untouched: %v", err)
	}
	data, err := os.ReadFile(filepath.Join(modsDir, modFileName))
	if err != nil || sha256Hex(data) != modSHA256 {
		t.Fatalf("installed mod failed SHA-256 verification")
	}
}

func TestEnsureDefaultsPreservesExistingConfig(t *testing.T) {
	mcDir := t.TempDir()
	if err := ensureDefaults(mcDir, false); err != nil {
		t.Fatal(err)
	}
	cfgPath := filepath.Join(mcDir, "config", "abyss-essentials.json")
	custom := `{"refreshSeconds":99}`
	_ = os.WriteFile(cfgPath, []byte(custom), 0o644)
	if err := ensureDefaults(mcDir, false); err != nil {
		t.Fatal(err)
	}
	got, _ := os.ReadFile(cfgPath)
	if strings.TrimSpace(string(got)) != custom {
		t.Fatalf("existing config was overwritten: %s", string(got))
	}
}

func TestDownloadFabricAPIVerifiesSHA512AndRejectsTamper(t *testing.T) {
	fakeJar := []byte("PK\x03\x04fake-fabric-api-jar")
	sum := sha512.Sum512(fakeJar)
	goodHash := hex.EncodeToString(sum[:])

	var srv *httptest.Server
	serveBad := false
	srv = httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		if strings.HasPrefix(r.URL.Path, "/meta") {
			h := goodHash
			if serveBad {
				h = strings.Repeat("0", 128)
			}
			_ = json.NewEncoder(w).Encode([]modrinthVersion{{
				VersionNumber: "0.119.4+1.21.4",
				Files: []modrinthFile{{
					URL:      srv.URL + "/file.jar",
					Filename: "fabric-api-0.119.4+1.21.4.jar",
					Primary:  true,
					Hashes:   map[string]string{"sha512": h},
				}},
			}})
			return
		}
		_, _ = w.Write(fakeJar)
	}))
	defer srv.Close()

	modsDir := t.TempDir()
	cfg := config{httpClient: srv.Client(), modrinthURL: srv.URL + "/meta"}
	name, err := downloadFabricAPI(cfg, modsDir)
	if err != nil || name != "fabric-api-0.119.4+1.21.4.jar" {
		t.Fatalf("expected clean verified download, got name=%q err=%v", name, err)
	}
	if found := findExistingFabricAPI(modsDir); found != name {
		t.Fatalf("expected existing Fabric API detection, got %q", found)
	}

	serveBad = true
	if _, err := downloadFabricAPI(cfg, t.TempDir()); err == nil {
		t.Fatalf("expected SHA-512 mismatch error on tampered JAR")
	}
}

func TestDryRunAndLauncherDetection(t *testing.T) {
	mcDir := t.TempDir()
	_ = os.WriteFile(filepath.Join(mcDir, "launcher_profiles_microsoft_store.json"), []byte("{}"), 0o600)
	if got := detectLauncherType(mcDir); got != "microsoft_store" {
		t.Fatalf("expected microsoft_store, got %q", got)
	}
	if err := runSetup(config{
		mcDir:               mcDir,
		dryRun:              true,
		skipFabricInstaller: true,
		skipFabricAPI:       true,
		noPause:             true,
		noLaunch:            true,
		httpClient:          http.DefaultClient,
	}); err != nil {
		t.Fatal(err)
	}
	if _, err := os.Stat(filepath.Join(mcDir, "mods", modFileName)); !os.IsNotExist(err) {
		t.Fatalf("dry-run should not write mod JAR")
	}
}
