package main

import (
	"context"
	"crypto/tls"
	"flag"
	"log"
	"os"
	"os/signal"
	"strconv"
	"sync"
	"syscall"
	"time"
)

func main() {
	devInsecure := flag.Bool("dev-insecure-loopback", false, "Allow plain TCP on 127.0.0.1 ONLY for local testing")
	flag.Parse()

	secret := []byte(os.Getenv("RELAY_SIGNING_SECRET"))
	if len(secret) < MinSecretBytes {
		log.Fatalf("RELAY_SIGNING_SECRET must be set and at least %d bytes long", MinSecretBytes)
	}

	cfg := RelayConfig{
		HostAddr:       envOr("RELAY_HOST_ADDR", ":25569"),
		GuestAddr:      envOr("RELAY_GUEST_ADDR", ":25570"),
		HealthAddr:     envOr("RELAY_HEALTH_ADDR", ":8080"),
		AdminAddr:      os.Getenv("RELAY_ADMIN_ADDR"),
		AdminSecret:    os.Getenv("RELAY_ADMIN_SECRET"),
		MaxSessions:    envInt("RELAY_MAX_SESSIONS", 100),
		MaxGuestsCap:   envInt("RELAY_MAX_GUESTS_PER_SESSION", 15),
		DefaultBpsCap:  int64(envInt("RELAY_DEFAULT_BYTES_PER_MIN", 60*1024*1024)), // 60 MB/min fair-use default
		SessionMaxAge:  time.Duration(envInt("RELAY_SESSION_MAX_MINUTES", 240)) * time.Minute,
		HeartbeatEvery: 20 * time.Second,
		IdleTimeout:    65 * time.Second,
		AllowInsecure:  *devInsecure,
	}

	certFile := os.Getenv("RELAY_TLS_CERT")
	keyFile := os.Getenv("RELAY_TLS_KEY")
	if certFile != "" && keyFile != "" {
		loader, err := newCertReloader(certFile, keyFile)
		if err != nil {
			log.Fatalf("failed to load TLS cert/key: %v", err)
		}
		cfg.TLSConfig = &tls.Config{
			MinVersion:     tls.VersionTLS12,
			GetCertificate: loader.getCertificate,
		}
	} else if !*devInsecure {
		log.Fatal("Refusing to start without TLS (set RELAY_TLS_CERT and RELAY_TLS_KEY, or pass --dev-insecure-loopback for localhost tests only)")
	}

	relay, err := NewRelayServer(cfg, secret)
	if err != nil {
		log.Fatalf("init relay: %v", err)
	}

	ctx, stop := signal.NotifyContext(context.Background(), os.Interrupt, syscall.SIGTERM)
	defer stop()

	if err := relay.Start(ctx); err != nil {
		log.Fatalf("start relay: %v", err)
	}
	if cfg.AdminAddr == "" && !*devInsecure {
		log.Println(`{"event":"admin_disabled","reason":"RELAY_ADMIN_ADDR_unset"}`)
	}
	log.Printf(`{"event":"relay_started","host":%q,"guest":%q,"health":%q,"adminSeparate":%t,"tls":%t}`,
		relay.HostListenAddr(), relay.GuestListenAddr(), relay.HealthListenAddr(), cfg.AdminAddr != "", cfg.TLSConfig != nil)

	<-ctx.Done()
	log.Println(`{"event":"relay_stopping"}`)
	relay.Close()
	log.Println(`{"event":"relay_stopped"}`)
}

func envOr(key, fallback string) string {
	if v := os.Getenv(key); v != "" {
		return v
	}
	return fallback
}

func envInt(key string, fallback int) int {
	v := os.Getenv(key)
	if v == "" {
		return fallback
	}
	n, err := strconv.Atoi(v)
	if err != nil || n <= 0 {
		return fallback
	}
	return n
}

type certReloader struct {
	certFile string
	keyFile  string
	mu       sync.RWMutex
	cert     *tls.Certificate
	modTime  time.Time
	lastChk  time.Time
}

func newCertReloader(certFile, keyFile string) (*certReloader, error) {
	c, err := tls.LoadX509KeyPair(certFile, keyFile)
	if err != nil {
		return nil, err
	}
	info, _ := os.Stat(certFile)
	var mt time.Time
	if info != nil {
		mt = info.ModTime()
	}
	return &certReloader{
		certFile: certFile,
		keyFile:  keyFile,
		cert:     &c,
		modTime:  mt,
		lastChk:  time.Now(),
	}, nil
}

func (r *certReloader) getCertificate(_ *tls.ClientHelloInfo) (*tls.Certificate, error) {
	r.mu.RLock()
	shouldCheck := time.Since(r.lastChk) > 5*time.Minute
	cur := r.cert
	r.mu.RUnlock()
	if !shouldCheck {
		return cur, nil
	}
	r.mu.Lock()
	defer r.mu.Unlock()
	r.lastChk = time.Now()
	info, err := os.Stat(r.certFile)
	if err == nil && info.ModTime().After(r.modTime) {
		if refreshed, loadErr := tls.LoadX509KeyPair(r.certFile, r.keyFile); loadErr == nil {
			r.cert = &refreshed
			r.modTime = info.ModTime()
			log.Println("Abyss Relay reloaded TLS certificate cleanly.")
		} else {
			log.Printf("TLS reload skipped due to error (keeping current cert): %v", loadErr)
		}
	}
	return r.cert, nil
}

