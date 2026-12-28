package main

import (
	"bufio"
	"bytes"
	"context"
	"crypto/ecdsa"
	"crypto/elliptic"
	"crypto/rand"
	"crypto/tls"
	"crypto/x509"
	"crypto/x509/pkix"
	"encoding/json"
	"fmt"
	"io"
	"math/big"
	"net"
	"net/http"
	"strings"
	"sync"
	"testing"
	"time"
)

func generateSelfSignedCert(t *testing.T) tls.Certificate {
	t.Helper()
	key, err := ecdsa.GenerateKey(elliptic.P256(), rand.Reader)
	if err != nil {
		t.Fatalf("generate ecdsa key: %v", err)
	}
	tmpl := x509.Certificate{
		SerialNumber: big.NewInt(1),
		Subject:      pkix.Name{CommonName: "127.0.0.1"},
		IPAddresses:  []net.IP{net.ParseIP("127.0.0.1")},
		DNSNames:     []string{"localhost"},
		NotBefore:    time.Now().Add(-time.Minute),
		NotAfter:     time.Now().Add(time.Hour),
		KeyUsage:     x509.KeyUsageDigitalSignature | x509.KeyUsageKeyEncipherment,
		ExtKeyUsage:  []x509.ExtKeyUsage{x509.ExtKeyUsageServerAuth},
	}
	der, err := x509.CreateCertificate(rand.Reader, &tmpl, &tmpl, &key.PublicKey, key)
	if err != nil {
		t.Fatalf("create self-signed cert: %v", err)
	}
	return tls.Certificate{
		Certificate: [][]byte{der},
		PrivateKey:  key,
	}
}

var testSecret = []byte("abyss-test-secret-key-minimum-32-bytes-long-12345")
var testAdmin = "abyss-admin-secret-key-minimum-32-bytes-long-6789"

func startTestRelay(t *testing.T, bpsCap int64) *RelayServer {
	t.Helper()
	relay, err := NewRelayServer(RelayConfig{
		HostAddr:       "127.0.0.1:0",
		GuestAddr:      "127.0.0.1:0",
		HealthAddr:     "127.0.0.1:0",
		AdminSecret:    testAdmin,
		MaxSessions:    16,
		MaxGuestsCap:   8,
		DefaultBpsCap:  bpsCap,
		SessionMaxAge:  5 * time.Minute,
		HeartbeatEvery: 5 * time.Second,
		IdleTimeout:    15 * time.Second,
		AllowInsecure:  true,
	}, testSecret)
	if err != nil {
		t.Fatalf("NewRelayServer: %v", err)
	}
	ctx, cancel := context.WithCancel(context.Background())
	t.Cleanup(func() {
		cancel()
		relay.Close()
	})
	if err := relay.Start(ctx); err != nil {
		t.Fatalf("Start: %v", err)
	}
	return relay
}

func startEchoHost(t *testing.T, relay *RelayServer, sid string, maxConn int, bpsCap int64) (net.Conn, func()) {
	t.Helper()
	token, err := SignToken(testSecret, TokenClaims{
		JTI:            fmt.Sprintf("host-%s-%d", sid, time.Now().UnixNano()),
		SessionID:      sid,
		Role:           RoleHost,
		UID:            "host-uid",
		MaxConnections: maxConn,
		MaxBytesPerMin: bpsCap,
		ExpiresAt:      time.Now().Add(2 * time.Minute).Unix(),
	})
	if err != nil {
		t.Fatalf("SignToken host: %v", err)
	}
	conn, err := net.Dial("tcp", relay.HostListenAddr())
	if err != nil {
		t.Fatalf("Dial host: %v", err)
	}
	if _, err := io.WriteString(conn, "HOST_HELLO "+token+"\n"); err != nil {
		t.Fatalf("write HOST_HELLO: %v", err)
	}
	r := bufio.NewReader(conn)
	resp, err := r.ReadString('\n')
	if err != nil || !strings.HasPrefix(resp, "OK ") {
		t.Fatalf("expected OK from relay, got %q err=%v", resp, err)
	}

	var wmu sync.Mutex
	done := make(chan struct{})
	go func() {
		defer close(done)
		for {
			f, err := ReadFrame(r)
			if err != nil {
				return
			}
			switch f.Type {
			case FramePing:
				wmu.Lock()
				_ = WriteFrame(conn, Frame{Type: FramePong, StreamID: 0})
				wmu.Unlock()
			case FrameData:
				wmu.Lock()
				_ = WriteFrame(conn, Frame{Type: FrameData, StreamID: f.StreamID, Payload: f.Payload})
				wmu.Unlock()
			}
		}
	}()
	return conn, func() {
		_ = conn.Close()
		<-done
	}
}

func dialGuest(t *testing.T, relay *RelayServer, token string) (net.Conn, string) {
	t.Helper()
	conn, err := net.Dial("tcp", relay.GuestListenAddr())
	if err != nil {
		t.Fatalf("Dial guest: %v", err)
	}
	if _, err := io.WriteString(conn, "GUEST_HELLO "+token+"\n"); err != nil {
		t.Fatalf("write GUEST_HELLO: %v", err)
	}
	r := bufio.NewReader(conn)
	line, err := r.ReadString('\n')
	if err != nil {
		t.Fatalf("read guest resp: %v", err)
	}
	return conn, strings.TrimSpace(line)
}

func TestRelayEndToEndMultipleGuestsAndHealth(t *testing.T) {
	relay := startTestRelay(t, 1024*1024)
	_, stopHost := startEchoHost(t, relay, "sess-multi", 3, 1024*1024)
	defer stopHost()

	var wg sync.WaitGroup
	for i := 0; i < 3; i++ {
		wg.Add(1)
		go func(idx int) {
			defer wg.Done()
			tok, err := SignToken(testSecret, TokenClaims{
				JTI:       fmt.Sprintf("guest-%d-%d", idx, time.Now().UnixNano()),
				SessionID: "sess-multi",
				Role:      RoleGuest,
				UID:       fmt.Sprintf("guest-%d", idx),
				ExpiresAt: time.Now().Add(2 * time.Minute).Unix(),
			})
			if err != nil {
				t.Errorf("SignToken: %v", err)
				return
			}
			c, status := dialGuest(t, relay, tok)
			defer c.Close()
			if status != "OK" {
				t.Errorf("guest %d expected OK, got %q", idx, status)
				return
			}
			payload := []byte(fmt.Sprintf("mc-packet-from-guest-%d", idx))
			if _, err := c.Write(payload); err != nil {
				t.Errorf("write: %v", err)
				return
			}
			got := make([]byte, len(payload))
			if _, err := io.ReadFull(c, got); err != nil {
				t.Errorf("read: %v", err)
				return
			}
			if !bytes.Equal(payload, got) {
				t.Errorf("echo mismatch: got %q want %q", got, payload)
			}
		}(i)
	}
	wg.Wait()

	// 4th guest token succeeds only after others close; verify health endpoint returns JSON ok.
	resp, err := http.Get("http://" + relay.HealthListenAddr() + "/healthz")
	if err != nil {
		t.Fatalf("healthz: %v", err)
	}
	defer resp.Body.Close()
	var health map[string]any
	if err := json.NewDecoder(resp.Body).Decode(&health); err != nil {
		t.Fatalf("decode health: %v", err)
	}
	if health["status"] != "ok" {
		t.Fatalf("expected status ok, got %v", health)
	}
}

func TestRelayRejectsExpiredInvalidReplayedAndWrongRoleTokens(t *testing.T) {
	relay := startTestRelay(t, 1024*1024)
	_, stopHost := startEchoHost(t, relay, "sess-sec", 2, 1024*1024)
	defer stopHost()

	// Expired
	expired, _ := SignToken(testSecret, TokenClaims{
		JTI: "exp1", SessionID: "sess-sec", Role: RoleGuest, UID: "u1",
		ExpiresAt: time.Now().Add(-10 * time.Second).Unix(),
	})
	c1, st1 := dialGuest(t, relay, expired)
	_ = c1.Close()
	if st1 != "ERR unauthorized" {
		t.Fatalf("expired token should fail, got %q", st1)
	}

	// Wrong signature
	badSig, _ := SignToken([]byte("different-secret-key-at-least-32-bytes-long-99999"), TokenClaims{
		JTI: "bad1", SessionID: "sess-sec", Role: RoleGuest, UID: "u1",
		ExpiresAt: time.Now().Add(time.Minute).Unix(),
	})
	c2, st2 := dialGuest(t, relay, badSig)
	_ = c2.Close()
	if st2 != "ERR unauthorized" {
		t.Fatalf("bad sig token should fail, got %q", st2)
	}

	// Wrong role (host token used as guest)
	wrongRole, _ := SignToken(testSecret, TokenClaims{
		JTI: "role1", SessionID: "sess-sec", Role: RoleHost, UID: "u1",
		ExpiresAt: time.Now().Add(time.Minute).Unix(),
	})
	c3, st3 := dialGuest(t, relay, wrongRole)
	_ = c3.Close()
	if st3 != "ERR unauthorized" {
		t.Fatalf("wrong role should fail, got %q", st3)
	}

	// Replay protection (same JTI)
	valid, _ := SignToken(testSecret, TokenClaims{
		JTI: "once-only", SessionID: "sess-sec", Role: RoleGuest, UID: "u1",
		ExpiresAt: time.Now().Add(time.Minute).Unix(),
	})
	c4, st4 := dialGuest(t, relay, valid)
	defer c4.Close()
	if st4 != "OK" {
		t.Fatalf("first use should succeed, got %q", st4)
	}
	c5, st5 := dialGuest(t, relay, valid)
	_ = c5.Close()
	if st5 != "ERR unauthorized" {
		t.Fatalf("replayed token should fail, got %q", st5)
	}
}

func TestRelayEnforcesMaxGuestsAndHostDisconnectCleanup(t *testing.T) {
	relay := startTestRelay(t, 1024*1024)
	hostConn, stopHost := startEchoHost(t, relay, "sess-cap", 1, 1024*1024)

	t1, _ := SignToken(testSecret, TokenClaims{
		JTI: "cap-1", SessionID: "sess-cap", Role: RoleGuest, UID: "u1",
		ExpiresAt: time.Now().Add(time.Minute).Unix(),
	})
	g1, st1 := dialGuest(t, relay, t1)
	defer g1.Close()
	if st1 != "OK" {
		t.Fatalf("guest 1 expected OK, got %q", st1)
	}

	t2, _ := SignToken(testSecret, TokenClaims{
		JTI: "cap-2", SessionID: "sess-cap", Role: RoleGuest, UID: "u2",
		ExpiresAt: time.Now().Add(time.Minute).Unix(),
	})
	g2, st2 := dialGuest(t, relay, t2)
	_ = g2.Close()
	if st2 != "ERR session_full" {
		t.Fatalf("guest 2 expected ERR session_full, got %q", st2)
	}

	// Host disconnects -> guest stream must close cleanly & session removed
	_ = hostConn.Close()
	stopHost()
	_ = g1.SetReadDeadline(time.Now().Add(2 * time.Second))
	buf := make([]byte, 8)
	if _, err := g1.Read(buf); err == nil {
		t.Fatalf("expected guest connection to close after host disconnect")
	}

	// New guest after host disconnect must get ERR session_offline
	t3, _ := SignToken(testSecret, TokenClaims{
		JTI: "cap-3", SessionID: "sess-cap", Role: RoleGuest, UID: "u3",
		ExpiresAt: time.Now().Add(time.Minute).Unix(),
	})
	g3, st3 := dialGuest(t, relay, t3)
	_ = g3.Close()
	if st3 != "ERR session_offline" {
		t.Fatalf("expected ERR session_offline after host disconnect, got %q", st3)
	}
}

func TestRelayBandwidthLimitAndAdminStop(t *testing.T) {
	relay := startTestRelay(t, 64) // tiny 64 B/min cap
	_, stopHost := startEchoHost(t, relay, "sess-bw", 2, 64)
	defer stopHost()

	tok, _ := SignToken(testSecret, TokenClaims{
		JTI: "bw-1", SessionID: "sess-bw", Role: RoleGuest, UID: "u1",
		ExpiresAt: time.Now().Add(time.Minute).Unix(),
	})
	g, st := dialGuest(t, relay, tok)
	defer g.Close()
	if st != "OK" {
		t.Fatalf("expected OK, got %q", st)
	}
	// Exceed 64-byte budget -> relay must close guest stream
	_, _ = g.Write(make([]byte, 200))
	_ = g.SetReadDeadline(time.Now().Add(2 * time.Second))
	if _, err := g.Read(make([]byte, 16)); err == nil {
		t.Fatalf("expected stream closure on bandwidth cap exceeded")
	}

	// Admin stop requires exact bearer secret
	reqUnauth, _ := http.NewRequest(http.MethodPost, "http://"+relay.HealthListenAddr()+"/internal/sessions/sess-bw/stop", nil)
	respUnauth, err := http.DefaultClient.Do(reqUnauth)
	if err != nil {
		t.Fatalf("unauth admin req: %v", err)
	}
	_ = respUnauth.Body.Close()
	if respUnauth.StatusCode != http.StatusUnauthorized {
		t.Fatalf("expected 401 on unauthorized admin stop, got %d", respUnauth.StatusCode)
	}

	reqAuth, _ := http.NewRequest(http.MethodPost, "http://"+relay.HealthListenAddr()+"/internal/sessions/sess-bw/stop", nil)
	reqAuth.Header.Set("Authorization", "Bearer "+testAdmin)
	respAuth, err := http.DefaultClient.Do(reqAuth)
	if err != nil {
		t.Fatalf("auth admin req: %v", err)
	}
	_ = respAuth.Body.Close()
	if respAuth.StatusCode != http.StatusOK {
		t.Fatalf("expected 200 on authorized admin stop, got %d", respAuth.StatusCode)
	}
}

func TestRelayAdminKickSingleGuestAndSeparateAdminListener(t *testing.T) {
	relay, err := NewRelayServer(RelayConfig{
		HostAddr:       "127.0.0.1:0",
		GuestAddr:      "127.0.0.1:0",
		HealthAddr:     "127.0.0.1:0",
		AdminAddr:      "127.0.0.1:0",
		AdminSecret:    testAdmin,
		MaxSessions:    8,
		MaxGuestsCap:   4,
		DefaultBpsCap:  1024 * 1024,
		SessionMaxAge:  5 * time.Minute,
		HeartbeatEvery: 5 * time.Second,
		IdleTimeout:    15 * time.Second,
		AllowInsecure:  true,
	}, testSecret)
	if err != nil {
		t.Fatalf("NewRelayServer: %v", err)
	}
	ctx, cancel := context.WithCancel(context.Background())
	t.Cleanup(func() {
		cancel()
		relay.Close()
	})
	if err := relay.Start(ctx); err != nil {
		t.Fatalf("Start: %v", err)
	}

	_, stopHost := startEchoHost(t, relay, "sess-kick", 4, 1024*1024)
	defer stopHost()

	t1, _ := SignToken(testSecret, TokenClaims{
		JTI: "kick-g1", SessionID: "sess-kick", Role: RoleGuest, UID: "uid-target",
		ExpiresAt: time.Now().Add(time.Minute).Unix(),
	})
	g1, st1 := dialGuest(t, relay, t1)
	defer g1.Close()
	if st1 != "OK" {
		t.Fatalf("g1 expected OK, got %q", st1)
	}

	t2, _ := SignToken(testSecret, TokenClaims{
		JTI: "kick-g2", SessionID: "sess-kick", Role: RoleGuest, UID: "uid-stay",
		ExpiresAt: time.Now().Add(time.Minute).Unix(),
	})
	g2, st2 := dialGuest(t, relay, t2)
	defer g2.Close()
	if st2 != "OK" {
		t.Fatalf("g2 expected OK, got %q", st2)
	}

	// Admin route must NOT be served on public health listener when AdminAddr is set.
	reqPub, _ := http.NewRequest(http.MethodPost, "http://"+relay.HealthListenAddr()+"/internal/sessions/sess-kick/kick/uid-target", nil)
	reqPub.Header.Set("Authorization", "Bearer "+testAdmin)
	respPub, err := http.DefaultClient.Do(reqPub)
	if err != nil {
		t.Fatalf("pub admin req: %v", err)
	}
	_ = respPub.Body.Close()
	if respPub.StatusCode != http.StatusNotFound {
		t.Fatalf("expected 404 on public health listener for admin route, got %d", respPub.StatusCode)
	}

	// Authorized single-guest kick on AdminAddr disconnects uid-target ONLY.
	reqKick, _ := http.NewRequest(http.MethodPost, "http://"+relay.AdminListenAddr()+"/internal/sessions/sess-kick/kick/uid-target", nil)
	reqKick.Header.Set("Authorization", "Bearer "+testAdmin)
	respKick, err := http.DefaultClient.Do(reqKick)
	if err != nil {
		t.Fatalf("kick req: %v", err)
	}
	var res map[string]any
	_ = json.NewDecoder(respKick.Body).Decode(&res)
	_ = respKick.Body.Close()
	if respKick.StatusCode != http.StatusOK || res["kicked"] != float64(1) {
		t.Fatalf("expected kicked=1, got status=%d body=%v", respKick.StatusCode, res)
	}

	_ = g1.SetReadDeadline(time.Now().Add(2 * time.Second))
	if _, err := g1.Read(make([]byte, 8)); err == nil {
		t.Fatalf("expected kicked guest g1 to disconnect")
	}

	// Guest g2 must remain healthy and echo data.
	msg := []byte("still-alive")
	if _, err := g2.Write(msg); err != nil {
		t.Fatalf("g2 write after kick: %v", err)
	}
	got := make([]byte, len(msg))
	if _, err := io.ReadFull(g2, got); err != nil {
		t.Fatalf("g2 read after kick: %v", err)
	}
	if !bytes.Equal(msg, got) {
		t.Fatalf("g2 echo mismatch: %q != %q", got, msg)
	}
}

func TestRelaySlowGuestDoesNotBlockOtherGuests(t *testing.T) {
	relay := startTestRelay(t, 32*1024*1024)
	hostConn, stopHost := startEchoHost(t, relay, "sess-hol", 4, 32*1024*1024)
	defer stopHost()

	// Connect slow guest that NEVER reads its socket.
	tSlow, _ := SignToken(testSecret, TokenClaims{
		JTI: "hol-slow", SessionID: "sess-hol", Role: RoleGuest, UID: "uid-slow",
		ExpiresAt: time.Now().Add(time.Minute).Unix(),
	})
	slow, stSlow := dialGuest(t, relay, tSlow)
	defer slow.Close()
	if stSlow != "OK" {
		t.Fatalf("slow expected OK, got %q", stSlow)
	}

	// Connect healthy guest.
	tFast, _ := SignToken(testSecret, TokenClaims{
		JTI: "hol-fast", SessionID: "sess-hol", Role: RoleGuest, UID: "uid-fast",
		ExpiresAt: time.Now().Add(time.Minute).Unix(),
	})
	fast, stFast := dialGuest(t, relay, tFast)
	defer fast.Close()
	if stFast != "OK" {
		t.Fatalf("fast expected OK, got %q", stFast)
	}

	// Flood frames aimed at stream 1 (slow guest) until its send queue fills.
	chunk := bytes.Repeat([]byte("X"), 16*1024)
	for i := 0; i < 128; i++ {
		_, _ = slow.Write(chunk)
	}
	_ = hostConn

	// Fast guest must still echo cleanly without being blocked.
	_ = fast.SetDeadline(time.Now().Add(2 * time.Second))
	ping := []byte("fast-guest-ok")
	if _, err := fast.Write(ping); err != nil {
		t.Fatalf("fast write: %v", err)
	}
	got := make([]byte, len(ping))
	if _, err := io.ReadFull(fast, got); err != nil {
		t.Fatalf("fast read blocked by slow guest: %v", err)
	}
	if !bytes.Equal(ping, got) {
		t.Fatalf("fast echo mismatch: %q != %q", got, ping)
	}
}

func TestRelayReadyAndStrictAdminIsolation(t *testing.T) {
	// Generate ephemeral TLS cert to verify non-insecure mode strictly hides /internal/sessions/.
	cert := generateSelfSignedCert(t)
	relay, err := NewRelayServer(RelayConfig{
		HostAddr:      "127.0.0.1:0",
		GuestAddr:     "127.0.0.1:0",
		HealthAddr:    "127.0.0.1:0",
		AdminAddr:     "",
		AdminSecret:   testAdmin,
		TLSConfig:     &tls.Config{Certificates: []tls.Certificate{cert}, MinVersion: tls.VersionTLS12},
		AllowInsecure: false,
	}, testSecret)
	if err != nil {
		t.Fatalf("init tls relay: %v", err)
	}
	ctx, cancel := context.WithCancel(context.Background())
	defer cancel()
	if err := relay.Start(ctx); err != nil {
		t.Fatalf("start tls relay: %v", err)
	}
	defer relay.Close()

	// /readyz must return 200 ready
	respReady, err := http.Get("http://" + relay.HealthListenAddr() + "/readyz")
	if err != nil {
		t.Fatalf("readyz req: %v", err)
	}
	var readyBody map[string]any
	_ = json.NewDecoder(respReady.Body).Decode(&readyBody)
	_ = respReady.Body.Close()
	if respReady.StatusCode != http.StatusOK || readyBody["status"] != "ready" {
		t.Fatalf("expected 200 ready, got %d %v", respReady.StatusCode, readyBody)
	}

	// /internal/sessions/ must NOT be mounted on public health listener when AdminAddr is empty and AllowInsecure=false.
	req, _ := http.NewRequest(http.MethodPost, "http://"+relay.HealthListenAddr()+"/internal/sessions/any/stop", nil)
	req.Header.Set("Authorization", "Bearer "+testAdmin)
	resp, err := http.DefaultClient.Do(req)
	if err != nil {
		t.Fatalf("admin probe: %v", err)
	}
	_ = resp.Body.Close()
	if resp.StatusCode != http.StatusNotFound {
		t.Fatalf("expected 404 when AdminAddr unset in TLS mode, got %d", resp.StatusCode)
	}
}


