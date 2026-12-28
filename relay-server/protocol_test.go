package main

import (
	"bufio"
	"bytes"
	"context"
	"encoding/json"
	"fmt"
	"io"
	"net"
	"net/http"
	"strings"
	"sync"
	"testing"
	"time"
)

type syncBuffer struct {
	mu  sync.Mutex
	buf bytes.Buffer
}

func (b *syncBuffer) Write(p []byte) (int, error) {
	b.mu.Lock()
	defer b.mu.Unlock()
	return b.buf.Write(p)
}

func (b *syncBuffer) String() string {
	b.mu.Lock()
	defer b.mu.Unlock()
	return b.buf.String()
}

func TestControlProtocolEndToEndAndIsolation(t *testing.T) {
	var logBuf syncBuffer
	relay, err := NewRelayServer(RelayConfig{
		HostAddr:            "127.0.0.1:0",
		GuestAddr:           "127.0.0.1:0",
		HealthAddr:          "127.0.0.1:0",
		AdminSecret:         testAdmin,
		MaxSessions:         4,
		MaxGuestsCap:        4,
		MaxGlobalConns:      16,
		MaxHandshakes:       8,
		MaxConnsPerIPPerMin: 100,
		DefaultBpsCap:       1024 * 1024,
		SessionMaxAge:       5 * time.Minute,
		HeartbeatEvery:      5 * time.Second,
		IdleTimeout:         15 * time.Second,
		AllowInsecure:       true,
		LogWriter:           &logBuf,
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

	// Register Session A and Session B using v1 JSON control handshake
	startJSONHost := func(sid string) (net.Conn, func()) {
		tok, _ := SignToken(testSecret, TokenClaims{
			JTI: "jh-" + sid, SessionID: sid, Role: RoleHost, UID: "host-" + sid,
			MaxConnections: 2, ExpiresAt: time.Now().Add(time.Minute).Unix(),
		})
		conn, err := net.Dial("tcp", relay.HostListenAddr())
		if err != nil {
			t.Fatalf("dial host %s: %v", sid, err)
		}
		if err := WriteControlMessage(conn, ControlMessage{
			Type: MsgHostRegister, SessionID: sid, RequestID: "req-" + sid, Auth: tok,
		}); err != nil {
			t.Fatalf("write HOST_REGISTER: %v", err)
		}
		r := bufio.NewReader(conn)
		line, err := r.ReadBytes('\n')
		if err != nil {
			t.Fatalf("read HOST_REGISTERED: %v", err)
		}
		ack, err := ParseControlMessage(line)
		if err != nil || ack.Type != MsgHostRegistered || ack.SessionID != sid || ack.RequestID != "req-"+sid {
			t.Fatalf("unexpected HOST_REGISTERED: msg=%+v err=%v", ack, err)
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
				if f.Type == FrameData {
					wmu.Lock()
					_ = WriteFrame(conn, Frame{Type: FrameData, StreamID: f.StreamID, Payload: append([]byte(sid+":"), f.Payload...)})
					wmu.Unlock()
				}
			}
		}()
		return conn, func() {
			_ = conn.Close()
			<-done
		}
	}

	_, stopA := startJSONHost("sess-a")
	defer stopA()
	_, stopB := startJSONHost("sess-b")
	defer stopB()

	// Guest for session A must only reach host A (cross-session isolation)
	gTokA, _ := SignToken(testSecret, TokenClaims{
		JTI: "jg-a-1", SessionID: "sess-a", Role: RoleGuest, UID: "guest-a",
		ExpiresAt: time.Now().Add(time.Minute).Unix(),
	})
	gc, err := net.Dial("tcp", relay.GuestListenAddr())
	if err != nil {
		t.Fatalf("dial guest: %v", err)
	}
	defer gc.Close()
	if err := WriteControlMessage(gc, ControlMessage{
		Type: MsgGuestRequest, SessionID: "sess-a", RequestID: "greq-1", Auth: gTokA,
	}); err != nil {
		t.Fatalf("write GUEST_REQUEST: %v", err)
	}
	gr := bufio.NewReader(gc)
	authLine, err := gr.ReadBytes('\n')
	if err != nil {
		t.Fatalf("read GUEST_AUTHORIZED: %v", err)
	}
	authMsg, err := ParseControlMessage(authLine)
	if err != nil || authMsg.Type != MsgGuestAuthorized || authMsg.SessionID != "sess-a" || authMsg.StreamID == 0 {
		t.Fatalf("bad GUEST_AUTHORIZED: %+v err=%v", authMsg, err)
	}
	connLine, err := gr.ReadBytes('\n')
	if err != nil {
		t.Fatalf("read GUEST_CONNECTED: %v", err)
	}
	connMsg, err := ParseControlMessage(connLine)
	if err != nil || connMsg.Type != MsgGuestConnected {
		t.Fatalf("bad GUEST_CONNECTED: %+v err=%v", connMsg, err)
	}

	msg := []byte("hello-world")
	if _, err := gc.Write(msg); err != nil {
		t.Fatalf("guest write: %v", err)
	}
	want := append([]byte("sess-a:"), msg...)
	got := make([]byte, len(want))
	if _, err := io.ReadFull(gr, got); err != nil {
		t.Fatalf("guest read: %v", err)
	}
	if !bytes.Equal(got, want) {
		t.Fatalf("cross-session isolation failed: got %q want %q", got, want)
	}

	// HEARTBEAT -> HEARTBEAT_ACK
	hbConn, err := net.Dial("tcp", relay.GuestListenAddr())
	if err != nil {
		t.Fatalf("dial hb: %v", err)
	}
	_ = WriteControlMessage(hbConn, ControlMessage{Type: MsgHeartbeat, RequestID: "hb-1"})
	hbLine, err := bufio.NewReader(hbConn).ReadBytes('\n')
	_ = hbConn.Close()
	if err != nil {
		t.Fatalf("read heartbeat ack: %v", err)
	}
	hbAck, err := ParseControlMessage(hbLine)
	if err != nil || hbAck.Type != MsgHeartbeatAck || hbAck.RequestID != "hb-1" {
		t.Fatalf("bad HEARTBEAT_ACK: %+v err=%v", hbAck, err)
	}

	// Verify /readyz and expanded /healthz metrics
	rResp, err := http.Get("http://" + relay.HealthListenAddr() + "/readyz")
	if err != nil || rResp.StatusCode != http.StatusOK {
		t.Fatalf("readyz failed: err=%v status=%v", err, rResp)
	}
	var readyBody map[string]any
	_ = json.NewDecoder(rResp.Body).Decode(&readyBody)
	_ = rResp.Body.Close()
	if readyBody["ready"] != true || readyBody["protocolVersion"] != float64(1) {
		t.Fatalf("unexpected readyz payload: %v", readyBody)
	}

	hResp, err := http.Get("http://" + relay.HealthListenAddr() + "/healthz")
	if err != nil {
		t.Fatalf("healthz: %v", err)
	}
	var healthBody map[string]any
	_ = json.NewDecoder(hResp.Body).Decode(&healthBody)
	_ = hResp.Body.Close()
	if healthBody["relayAllocations"].(float64) < 2 || healthBody["totalSessions"].(float64) < 2 {
		t.Fatalf("expected relayAllocations>=2 & totalSessions>=2, got %v", healthBody)
	}

	// Ensure logs never leaked raw tokens
	if strings.Contains(logBuf.String(), gTokA) {
		t.Fatalf("structured log leaked guest token!")
	}
}

func TestControlProtocolSecurityRejections(t *testing.T) {
	cases := []struct {
		name string
		raw  string
		want error
	}{
		{"wrong_version", `{"v":99,"type":"HOST_REGISTER"}`, ErrControlVersion},
		{"unknown_type", `{"v":1,"type":"OPEN_PROXY"}`, ErrControlType},
		{"arbitrary_destination", `{"v":1,"type":"GUEST_REQUEST","dest":"127.0.0.1:22"}`, ErrControlMalformed},
		{"trailing_garbage", `{"v":1,"type":"HEARTBEAT"}{"extra":1}`, ErrControlMalformed},
		{"oversized", `{"v":1,"type":"HEARTBEAT","message":"` + strings.Repeat("a", MaxControlMessageBytes) + `"}`, ErrControlTooLarge},
	}
	for _, tc := range cases {
		t.Run(tc.name, func(t *testing.T) {
			_, err := ParseControlMessage([]byte(tc.raw))
			if err != tc.want {
				t.Fatalf("case %s: got %v want %v", tc.name, err, tc.want)
			}
		})
	}
}

func TestRelayRateLimitingAndJTIBound(t *testing.T) {
	relay, err := NewRelayServer(RelayConfig{
		HostAddr:            "127.0.0.1:0",
		GuestAddr:           "127.0.0.1:0",
		HealthAddr:          "127.0.0.1:0",
		AdminSecret:         testAdmin,
		MaxSessions:         4,
		MaxGuestsCap:        2,
		MaxGlobalConns:      8,
		MaxHandshakes:       4,
		MaxConnsPerIPPerMin: 2,
		AllowInsecure:       true,
		QuietLogs:           true,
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

	var rateLimited bool
	for i := 0; i < 4; i++ {
		c, err := net.Dial("tcp", relay.GuestListenAddr())
		if err != nil {
			continue
		}
		_, _ = io.WriteString(c, "GUEST_HELLO invalid\n")
		line, _ := bufio.NewReader(c).ReadString('\n')
		_ = c.Close()
		if strings.TrimSpace(line) == "ERR rate_limited" {
			rateLimited = true
			break
		}
	}
	if !rateLimited {
		t.Fatalf("expected ERR rate_limited after exceeding per-IP connection limit")
	}

	// Verify bounded JTI replay map fails closed
	v, err := NewTokenVerifier(testSecret)
	if err != nil {
		t.Fatalf("NewTokenVerifier: %v", err)
	}
	v.maxUsed = 2
	now := time.Now()
	for i := 0; i < 2; i++ {
		tok, _ := SignToken(testSecret, TokenClaims{
			JTI: fmt.Sprintf("bound-%d", i), SessionID: "s", Role: RoleGuest, UID: "u", ExpiresAt: now.Add(time.Minute).Unix(),
		})
		if _, err := v.VerifyAndConsume(tok, RoleGuest, now); err != nil {
			t.Fatalf("token %d unexpectedly rejected: %v", i, err)
		}
	}
	tok3, _ := SignToken(testSecret, TokenClaims{
		JTI: "bound-3", SessionID: "s", Role: RoleGuest, UID: "u", ExpiresAt: now.Add(time.Minute).Unix(),
	})
	if _, err := v.VerifyAndConsume(tok3, RoleGuest, now); err != ErrTokenReplayStoreFull {
		t.Fatalf("expected ErrTokenReplayStoreFull, got %v", err)
	}

	// Verify secret-safe logger redacts sensitive keys
	var buf bytes.Buffer
	logger := NewStructuredLogger(&buf)
	logger.Log("info", "test", map[string]any{
		"guestToken":   "super-secret-value",
		"inviteSecret": "raw-invite",
		"sessionId":    "safe-id",
	})
	logged := buf.String()
	if strings.Contains(logged, "super-secret-value") || strings.Contains(logged, "raw-invite") || !strings.Contains(logged, "safe-id") {
		t.Fatalf("logger failed to redact secrets safely: %s", logged)
	}
}
