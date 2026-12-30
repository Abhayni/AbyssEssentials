// Abyss Essentials Automated Setup (Minecraft 1.21.4 / Fabric / Java 21)
// Zero-dependency standalone installer embedding the verified mod JAR directly.
package main

import (
	"bufio"
	"bytes"
	"crypto/sha256"
	"crypto/sha512"
	_ "embed"
	"encoding/hex"
	"encoding/json"
	"errors"
	"flag"
	"fmt"
	"io"
	"net/http"
	"net/url"
	"os"
	"os/exec"
	"path/filepath"
	"regexp"
	"runtime"
	"strconv"
	"strings"
	"time"
)

const (
	mcVersion       = "1.21.4"
	minFabricLoader = "0.20.1"
	modFileName     = "abyss-essentials-1.21.4-0.1.0.jar"
	modSHA256       = "21b4282c4611bc61a66eb9925b3204b6138d03ae26bf71e5cd3cbe43777e7fea"

	fabricLoaderMetaURL    = "https://meta.fabricmc.net/v2/versions/loader/" + mcVersion
	fabricInstallerMetaURL = "https://meta.fabricmc.net/v2/versions/installer"
	modrinthFabricAPIURL   = `https://api.modrinth.com/v2/project/fabric-api/version?game_versions=%5B%221.21.4%22%5D&loaders=%5B%22fabric%22%5D`
	adoptiumURL            = "https://adoptium.net/temurin/releases/?version=21"
)

//go:embed assets/abyss-essentials-1.21.4-0.1.0.jar
var embeddedModJar []byte

type config struct {
	mcDir               string
	dryRun              bool
	skipFabricInstaller bool
	skipFabricAPI       bool
	noPause             bool
	noLaunch            bool
	httpClient          *http.Client
	loaderMetaURL       string
	installerMetaURL    string
	modrinthURL         string
}

type fabricLoaderEntry struct {
	Loader struct {
		Version string `json:"version"`
		Stable  bool   `json:"stable"`
	} `json:"loader"`
}

type fabricInstallerEntry struct {
	URL     string `json:"url"`
	Version string `json:"version"`
	Stable  bool   `json:"stable"`
}

type modrinthVersion struct {
	VersionNumber string         `json:"version_number"`
	Files         []modrinthFile `json:"files"`
}

type modrinthFile struct {
	URL      string            `json:"url"`
	Filename string            `json:"filename"`
	Primary  bool              `json:"primary"`
	Hashes   map[string]string `json:"hashes"`
}

var javaVersionRe = regexp.MustCompile(`version "(\d+)(?:\.(\d+))?`)

func main() {
	var cfg config
	flag.StringVar(&cfg.mcDir, "mc-dir", defaultMinecraftDir(), "Path to .minecraft directory")
	flag.BoolVar(&cfg.dryRun, "dry-run", false, "Preview actions without modifying files or running installers")
	flag.BoolVar(&cfg.skipFabricInstaller, "skip-fabric-installer", false, "Skip installing Fabric Loader profile")
	flag.BoolVar(&cfg.skipFabricAPI, "skip-fabric-api", false, "Skip downloading Fabric API")
	flag.BoolVar(&cfg.noPause, "no-pause", false, "Do not wait for Enter before exiting")
	flag.BoolVar(&cfg.noLaunch, "no-launch", false, "Do not prompt to launch Minecraft Launcher")
	flag.Parse()

	cfg.httpClient = &http.Client{Timeout: 45 * time.Second}
	cfg.loaderMetaURL = fabricLoaderMetaURL
	cfg.installerMetaURL = fabricInstallerMetaURL
	cfg.modrinthURL = modrinthFabricAPIURL

	printBanner(cfg)
	err := runSetup(cfg)
	if err != nil {
		fmt.Fprintf(os.Stderr, "\n[ERROR] Setup failed: %v\n", err)
		pauseIfInteractive(cfg.noPause)
		os.Exit(1)
	}
	if !cfg.dryRun && !cfg.noLaunch && runtime.GOOS == "windows" {
		promptLaunchMinecraft()
	}
	pauseIfInteractive(cfg.noPause)
}

func printBanner(cfg config) {
	fmt.Println("================================================================")
	fmt.Println("  Abyss Essentials - Automated Fabric 1.21.4 Setup")
	fmt.Println("  Includes 105 Free 3D Cosmetics | Friends | World Sharing")
	fmt.Println("================================================================")
	fmt.Printf("  Minecraft Folder : %s\n", cfg.mcDir)
	fmt.Printf("  Target Version   : Minecraft %s (Fabric >= %s, Java 21)\n", mcVersion, minFabricLoader)
	fmt.Printf("  Dry Run Mode     : %v\n\n", cfg.dryRun)
}

func runSetup(cfg config) error {
	// Step 0: Verify embedded mod JAR integrity before touching disk.
	gotHash := sha256Hex(embeddedModJar)
	if gotHash != modSHA256 {
		return fmt.Errorf("embedded JAR integrity check failed (got %s, want %s)", gotHash, modSHA256)
	}
	fmt.Printf("[1/5] Embedded %s verified (%d bytes, SHA-256 OK)\n", modFileName, len(embeddedModJar))

	// Step 1: Locate Java 21.
	javaPath, javaMajor := findJava21()
	if javaPath == "" {
		fmt.Printf("[2/5] WARNING: Java 21 was not found automatically.\n")
		fmt.Printf("      Download free Java 21 (Adoptium Temurin): %s\n", adoptiumURL)
		if !cfg.skipFabricInstaller && !cfg.dryRun {
			fmt.Println("      Skipping Fabric Loader auto-install until Java 21 is installed.")
			cfg.skipFabricInstaller = true
		}
	} else {
		fmt.Printf("[2/5] Java detected: %s (major version %d)\n", javaPath, javaMajor)
		if javaMajor < 21 {
			fmt.Printf("      WARNING: Java 21 is recommended for Minecraft %s. Download: %s\n", mcVersion, adoptiumURL)
		}
	}

	modsDir := filepath.Join(cfg.mcDir, "mods")
	if !cfg.dryRun {
		if err := os.MkdirAll(modsDir, 0o755); err != nil {
			return fmt.Errorf("create mods directory %s: %w", modsDir, err)
		}
	}

	// Step 2: Check / install Fabric Loader for MC 1.21.4.
	launcherType := detectLauncherType(cfg.mcDir)
	existingLoader := findInstalledFabricLoader(cfg.mcDir, mcVersion)
	if existingLoader != "" {
		fmt.Printf("[3/5] Fabric Loader for %s already installed: %s\n", mcVersion, existingLoader)
	} else if cfg.skipFabricInstaller {
		fmt.Printf("[3/5] Skipped Fabric Loader installer (--skip-fabric-installer or Java missing)\n")
	} else {
		if err := backupLauncherProfiles(cfg.mcDir, launcherType, cfg.dryRun); err != nil {
			fmt.Printf("      Note: profile backup skipped (%v)\n", err)
		}
		loaderVer, err := installFabricLoader(cfg, javaPath, launcherType)
		if err != nil {
			return fmt.Errorf("install Fabric Loader: %w", err)
		}
		fmt.Printf("[3/5] Fabric Loader %s installed for Minecraft %s (%s launcher)\n", loaderVer, mcVersion, launcherType)
	}

	// Step 3: Check / download Fabric API for MC 1.21.4 (SHA-512 verified).
	if cfg.skipFabricAPI {
		fmt.Println("[4/5] Skipped Fabric API download (--skip-fabric-api)")
	} else if existingAPI := findExistingFabricAPI(modsDir); existingAPI != "" {
		fmt.Printf("[4/5] Fabric API already installed: %s\n", existingAPI)
	} else {
		apiName, err := downloadFabricAPI(cfg, modsDir)
		if err != nil {
			return fmt.Errorf("download Fabric API: %w", err)
		}
		fmt.Printf("[4/5] Fabric API installed & SHA-512 verified: %s\n", apiName)
	}

	// Step 4: Install embedded Abyss Essentials JAR (backing up any older version).
	backedUp, err := installEmbeddedMod(modsDir, cfg.dryRun)
	if err != nil {
		return fmt.Errorf("install %s: %w", modFileName, err)
	}
	if len(backedUp) > 0 {
		fmt.Printf("      Moved older version(s) to mods/.abyss-backup/: %s\n", strings.Join(backedUp, ", "))
	}

	// Step 5: Seed default config & wardrobe directory without overwriting existing user settings.
	if err := ensureDefaults(cfg.mcDir, cfg.dryRun); err != nil {
		return fmt.Errorf("create default folders/config: %w", err)
	}

	fmt.Printf("[5/5] Installed %s -> %s\n", modFileName, filepath.Join(modsDir, modFileName))
	fmt.Println("\n================================================================")
	if cfg.dryRun {
		fmt.Println("  DRY RUN COMPLETE — No files were changed.")
	} else {
		fmt.Println("  SETUP COMPLETE!")
		fmt.Println("  1. Open Minecraft Launcher")
		fmt.Printf("  2. Select the 'fabric-loader-*-%s' profile and click Play\n", mcVersion)
		fmt.Println("  3. In-game hotkeys: [G] 105 Free 3D Cosmetics | [O] Friends | [H] Host World")
		fmt.Println("  (Tip: For Prism/Modrinth/Android Pojav/Zalith, copy the JARs from mods/)")
	}
	fmt.Println("================================================================")
	return nil
}

func defaultMinecraftDir() string {
	if runtime.GOOS == "windows" {
		if appData := os.Getenv("APPDATA"); appData != "" {
			return filepath.Join(appData, ".minecraft")
		}
	}
	if home, err := os.UserHomeDir(); err == nil {
		return filepath.Join(home, ".minecraft")
	}
	return ".minecraft"
}

func detectLauncherType(mcDir string) string {
	if _, err := os.Stat(filepath.Join(mcDir, "launcher_profiles_microsoft_store.json")); err == nil {
		return "microsoft_store"
	}
	return "win32"
}

func backupLauncherProfiles(mcDir, launcherType string, dryRun bool) error {
	name := "launcher_profiles.json"
	if launcherType == "microsoft_store" {
		name = "launcher_profiles_microsoft_store.json"
	}
	src := filepath.Join(mcDir, name)
	data, err := os.ReadFile(src)
	if err != nil {
		return err
	}
	if dryRun {
		fmt.Printf("      [dry-run] Would back up %s -> %s.abyss-backup\n", src, name)
		return nil
	}
	return os.WriteFile(src+".abyss-backup", data, 0o600)
}

func findInstalledFabricLoader(mcDir, targetMC string) string {
	entries, err := os.ReadDir(filepath.Join(mcDir, "versions"))
	if err != nil {
		return ""
	}
	prefix := "fabric-loader-"
	suffix := "-" + targetMC
	for _, e := range entries {
		if e.IsDir() && strings.HasPrefix(e.Name(), prefix) && strings.HasSuffix(e.Name(), suffix) {
			return e.Name()
		}
	}
	return ""
}

func findExistingFabricAPI(modsDir string) string {
	entries, err := os.ReadDir(modsDir)
	if err != nil {
		return ""
	}
	for _, e := range entries {
		lower := strings.ToLower(e.Name())
		if !e.IsDir() && strings.HasPrefix(lower, "fabric-api-") && strings.Contains(lower, mcVersion) && strings.HasSuffix(lower, ".jar") {
			return e.Name()
		}
	}
	return ""
}

func findJava21() (string, int) {
	candidates := []string{}
	if jh := os.Getenv("JAVA_HOME"); jh != "" {
		candidates = append(candidates, filepath.Join(jh, "bin", javaBinaryName()))
	}
	if p, err := exec.LookPath("java"); err == nil {
		candidates = append(candidates, p)
	}
	if runtime.GOOS == "windows" {
		for _, base := range []string{
			filepath.Join(os.Getenv("ProgramFiles"), "Eclipse Adoptium"),
			filepath.Join(os.Getenv("ProgramFiles"), "Java"),
			filepath.Join(os.Getenv("ProgramFiles"), "Microsoft"),
			filepath.Join(os.Getenv("LOCALAPPDATA"), "Packages", "Microsoft.4297127D64EC6_8wekyb3d8bbwe", "LocalCache", "Local", "runtime"),
		} {
			if base == "" {
				continue
			}
			matches, _ := filepath.Glob(filepath.Join(base, "*", "bin", "java.exe"))
			candidates = append(candidates, matches...)
			matches2, _ := filepath.Glob(filepath.Join(base, "*", "*", "*", "bin", "java.exe"))
			candidates = append(candidates, matches2...)
		}
	}

	bestPath := ""
	bestMajor := 0
	seen := map[string]bool{}
	for _, c := range candidates {
		if c == "" || seen[c] {
			continue
		}
		seen[c] = true
		if _, err := os.Stat(c); err != nil {
			continue
		}
		major := probeJavaMajor(c)
		if major >= 21 {
			return c, major
		}
		if major > bestMajor {
			bestMajor = major
			bestPath = c
		}
	}
	return bestPath, bestMajor
}

func javaBinaryName() string {
	if runtime.GOOS == "windows" {
		return "java.exe"
	}
	return "java"
}

func probeJavaMajor(javaExe string) int {
	cmd := exec.Command(javaExe, "-version")
	out, _ := cmd.CombinedOutput()
	return parseJavaMajorVersion(string(out))
}

func parseJavaMajorVersion(output string) int {
	m := javaVersionRe.FindStringSubmatch(output)
	if len(m) < 2 {
		return 0
	}
	major, err := strconv.Atoi(m[1])
	if err != nil {
		return 0
	}
	if major == 1 && len(m) >= 3 && m[2] != "" {
		if minor, err2 := strconv.Atoi(m[2]); err2 == nil {
			return minor
		}
	}
	return major
}

func installFabricLoader(cfg config, javaExe, launcherType string) (string, error) {
	loaderVer, err := fetchLatestFabricLoader(cfg.httpClient, cfg.loaderMetaURL)
	if err != nil {
		return "", err
	}
	installerURL, err := fetchLatestFabricInstallerURL(cfg.httpClient, cfg.installerMetaURL)
	if err != nil {
		return "", err
	}
	if err := requireHTTPSHost(installerURL, "maven.fabricmc.net"); err != nil {
		return "", err
	}
	if cfg.dryRun {
		fmt.Printf("      [dry-run] Would download %s and install Fabric Loader %s\n", installerURL, loaderVer)
		return loaderVer, nil
	}

	tmpFile, err := os.CreateTemp("", "abyss-fabric-installer-*.jar")
	if err != nil {
		return "", err
	}
	tmpPath := tmpFile.Name()
	tmpFile.Close()
	defer os.Remove(tmpPath)

	body, err := httpGetBytes(cfg.httpClient, installerURL, 16*1024*1024)
	if err != nil {
		return "", fmt.Errorf("download fabric installer: %w", err)
	}
	if err := os.WriteFile(tmpPath, body, 0o600); err != nil {
		return "", err
	}

	cmd := exec.Command(javaExe, "-jar", tmpPath, "client",
		"-dir", cfg.mcDir,
		"-mcversion", mcVersion,
		"-loader", loaderVer,
		"-launcher", launcherType)
	cmd.Stdout = os.Stdout
	cmd.Stderr = os.Stderr
	if err := cmd.Run(); err != nil {
		return "", fmt.Errorf("fabric installer exited with error: %w", err)
	}
	return loaderVer, nil
}

func fetchLatestFabricLoader(client *http.Client, metaURL string) (string, error) {
	data, err := httpGetBytes(client, metaURL, 2*1024*1024)
	if err != nil {
		return "", err
	}
	var entries []fabricLoaderEntry
	if err := json.Unmarshal(data, &entries); err != nil {
		return "", err
	}
	for _, e := range entries {
		if e.Loader.Stable && e.Loader.Version != "" {
			return e.Loader.Version, nil
		}
	}
	if len(entries) > 0 && entries[0].Loader.Version != "" {
		return entries[0].Loader.Version, nil
	}
	return "", errors.New("no Fabric loader version found for Minecraft " + mcVersion)
}

func fetchLatestFabricInstallerURL(client *http.Client, metaURL string) (string, error) {
	data, err := httpGetBytes(client, metaURL, 1*1024*1024)
	if err != nil {
		return "", err
	}
	var entries []fabricInstallerEntry
	if err := json.Unmarshal(data, &entries); err != nil {
		return "", err
	}
	for _, e := range entries {
		if e.Stable && e.URL != "" {
			return e.URL, nil
		}
	}
	if len(entries) > 0 && entries[0].URL != "" {
		return entries[0].URL, nil
	}
	return "", errors.New("no Fabric installer URL found")
}

func downloadFabricAPI(cfg config, modsDir string) (string, error) {
	metaBytes, err := httpGetBytes(cfg.httpClient, cfg.modrinthURL, 4*1024*1024)
	if err != nil {
		return "", err
	}
	file, err := selectFabricAPIFile(metaBytes)
	if err != nil {
		return "", err
	}
	if !strings.HasPrefix(cfg.modrinthURL, "http://127.0.0.1") && !strings.HasPrefix(cfg.modrinthURL, "http://[::1]") {
		if err := requireHTTPSHost(file.URL, "cdn.modrinth.com"); err != nil {
			return "", err
		}
	}
	if cfg.dryRun {
		fmt.Printf("      [dry-run] Would download Fabric API %s -> %s\n", file.Filename, filepath.Join(modsDir, file.Filename))
		return file.Filename, nil
	}
	jarBytes, err := httpGetBytes(cfg.httpClient, file.URL, 32*1024*1024)
	if err != nil {
		return "", err
	}
	wantSHA512 := strings.ToLower(strings.TrimSpace(file.Hashes["sha512"]))
	if wantSHA512 == "" {
		return "", errors.New("Modrinth response missing SHA-512 hash for Fabric API")
	}
	gotSum := sha512.Sum512(jarBytes)
	gotSHA512 := hex.EncodeToString(gotSum[:])
	if gotSHA512 != wantSHA512 {
		return "", fmt.Errorf("Fabric API SHA-512 mismatch (got %s, want %s)", gotSHA512[:16], wantSHA512[:16])
	}

	dest := filepath.Join(modsDir, filepath.Base(file.Filename))
	part := dest + ".part"
	if err := os.WriteFile(part, jarBytes, 0o644); err != nil {
		return "", err
	}
	if err := os.Rename(part, dest); err != nil {
		_ = os.Remove(part)
		return "", err
	}
	return filepath.Base(file.Filename), nil
}

func selectFabricAPIFile(metaBytes []byte) (modrinthFile, error) {
	var versions []modrinthVersion
	if err := json.Unmarshal(metaBytes, &versions); err != nil {
		return modrinthFile{}, err
	}
	for _, v := range versions {
		for _, f := range v.Files {
			if (f.Primary || len(v.Files) == 1) && strings.HasSuffix(strings.ToLower(f.Filename), ".jar") && f.URL != "" {
				return f, nil
			}
		}
	}
	return modrinthFile{}, errors.New("no compatible Fabric API JAR found for Minecraft " + mcVersion)
}

func installEmbeddedMod(modsDir string, dryRun bool) ([]string, error) {
	var backedUp []string
	entries, err := os.ReadDir(modsDir)
	if err == nil {
		backupDir := filepath.Join(modsDir, ".abyss-backup")
		for _, e := range entries {
			if e.IsDir() {
				continue
			}
			lower := strings.ToLower(e.Name())
			if strings.HasPrefix(lower, "abyss-essentials-") && strings.HasSuffix(lower, ".jar") && e.Name() != modFileName {
				backedUp = append(backedUp, e.Name())
				if !dryRun {
					if err := os.MkdirAll(backupDir, 0o755); err != nil {
						return backedUp, err
					}
					_ = os.Rename(filepath.Join(modsDir, e.Name()), filepath.Join(backupDir, e.Name()))
				}
			}
		}
	}
	if dryRun {
		fmt.Printf("      [dry-run] Would write %s (%d bytes)\n", filepath.Join(modsDir, modFileName), len(embeddedModJar))
		return backedUp, nil
	}
	dest := filepath.Join(modsDir, modFileName)
	part := dest + ".part"
	if err := os.WriteFile(part, embeddedModJar, 0o644); err != nil {
		return backedUp, err
	}
	written, err := os.ReadFile(part)
	if err != nil {
		_ = os.Remove(part)
		return backedUp, err
	}
	if sha256Hex(written) != modSHA256 {
		_ = os.Remove(part)
		return backedUp, errors.New("SHA-256 verification failed after writing mod JAR")
	}
	if err := os.Rename(part, dest); err != nil {
		_ = os.Remove(part)
		return backedUp, err
	}
	return backedUp, nil
}

func ensureDefaults(mcDir string, dryRun bool) error {
	wardrobeDir := filepath.Join(mcDir, "abyss_wardrobe")
	cfgDir := filepath.Join(mcDir, "config")
	cfgFile := filepath.Join(cfgDir, "abyss-essentials.json")
	if dryRun {
		return nil
	}
	if err := os.MkdirAll(wardrobeDir, 0o755); err != nil {
		return err
	}
	if err := os.MkdirAll(cfgDir, 0o755); err != nil {
		return err
	}
	if _, err := os.Stat(cfgFile); errors.Is(err, os.ErrNotExist) {
		defaultCfg := "{\n  \"refreshSeconds\": 25,\n  \"maxWorldPlayers\": 5,\n  \"worldPermission\": \"invite-only\",\n  \"quickEmoteId\": \"emote_cosmic_wave\"\n}\n"
		if err := os.WriteFile(cfgFile, []byte(defaultCfg), 0o644); err != nil {
			return err
		}
	}
	return nil
}

func httpGetBytes(client *http.Client, rawURL string, maxBytes int64) ([]byte, error) {
	req, err := http.NewRequest(http.MethodGet, rawURL, nil)
	if err != nil {
		return nil, err
	}
	req.Header.Set("User-Agent", "AbyssEssentialsSetup/0.1.0 (https://github.com/Abhayni/AbyssEssentials)")
	resp, err := client.Do(req)
	if err != nil {
		return nil, err
	}
	defer resp.Body.Close()
	if resp.StatusCode < 200 || resp.StatusCode >= 300 {
		return nil, fmt.Errorf("HTTP %d from %s", resp.StatusCode, rawURL)
	}
	var buf bytes.Buffer
	if _, err := io.Copy(&buf, io.LimitReader(resp.Body, maxBytes+1)); err != nil {
		return nil, err
	}
	if int64(buf.Len()) > maxBytes {
		return nil, fmt.Errorf("response from %s exceeded %d bytes", rawURL, maxBytes)
	}
	return buf.Bytes(), nil
}

func requireHTTPSHost(rawURL, expectedHost string) error {
	u, err := url.Parse(rawURL)
	if err != nil {
		return err
	}
	if u.Scheme != "https" {
		return fmt.Errorf("refusing non-HTTPS URL: %s", rawURL)
	}
	if !strings.EqualFold(u.Hostname(), expectedHost) {
		return fmt.Errorf("unexpected download host %q (expected %q)", u.Hostname(), expectedHost)
	}
	return nil
}

func sha256Hex(b []byte) string {
	sum := sha256.Sum256(b)
	return hex.EncodeToString(sum[:])
}

func promptLaunchMinecraft() {
	fmt.Print("\nLaunch Minecraft Launcher now? (Y/n): ")
	reader := bufio.NewReader(os.Stdin)
	ans, _ := reader.ReadString('\n')
	ans = strings.TrimSpace(strings.ToLower(ans))
	if ans == "n" || ans == "no" {
		return
	}
	for _, p := range []string{
		filepath.Join(os.Getenv("ProgramFiles(x86)"), "Minecraft Launcher", "MinecraftLauncher.exe"),
		filepath.Join(os.Getenv("ProgramFiles"), "Minecraft Launcher", "MinecraftLauncher.exe"),
	} {
		if _, err := os.Stat(p); err == nil {
			_ = exec.Command(p).Start()
			return
		}
	}
	_ = exec.Command("cmd", "/c", "start", "", "minecraft:").Start()
}

func pauseIfInteractive(noPause bool) {
	if noPause {
		return
	}
	fmt.Print("\nPress Enter to exit...")
	_, _ = bufio.NewReader(os.Stdin).ReadString('\n')
}
