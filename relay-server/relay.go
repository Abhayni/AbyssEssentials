package main

import (
	"bufio"
	"context"
	"crypto/subtle"
	"crypto/tls"
	"encoding/json"
	"errors"
	"io"
	"net"
	"net/http"
	"strings"
	"sync"
	"sync/atomic"
	"time"
)

type RelayConfig struct {
	HostAddr            string
	GuestAddr           string
	HealthAddr          string
	AdminAddr           string // Optional separate listener for /internal/* admin endpoints
	AdminSecret         string
	MaxSessions         int
	MaxGuestsCap        int
	MaxGlobalConns      int
	MaxHandshakes       int
	MaxConnsPerIPPerMin int
	DefaultBpsCap       int64 // bytes per minute per session
	SessionMaxAge       time.Duration
	HeartbeatEvery      time.Duration
	IdleTimeout         time.Duration
	TLSConfig           *tls.Config
	AllowInsecure       bool
	LogWriter           io.Writer
	QuietLogs           bool
}

const (
	guestSendQueueSize = 64
	guestWriteTimeout  = 5 * time.Second
)

type RelayServer struct {
	cfg       RelayConfig
	verifier  *TokenVerifier
	logger    *StructuredLogger
	limiter   *ConnRateLimiter
	hsSem     chan struct{}
	startedAt time.Time

	hostLn   net.Listener
	guestLn  net.Listener
	healthLn net.Listener
	adminLn  net.Listener
	httpSrv  *http.Server
	adminSrv *http.Server

	mu       sync.RWMutex
	sessions map[string]*hostSession

	bytesRelayed       atomic.Int64
	activeGuests       atomic.Int64
	activeConns        atomic.Int64
	totalSessions      atomic.Int64
	relayAllocations   atomic.Int64
	failedConnections  atomic.Int64
	cleanedSessions    atomic.Int64
	rateLimitedConns   atomic.Int64
	lastSessionDurMs   atomic.Int64
	closed             atomic.Bool
}

type hostSession struct {
	id             string
	hostUID        string
	conn           net.Conn
	writeMu        sync.Mutex
	jsonControl    bool
	maxGuests      int
	maxBytesPerMin int64
	createdAt      time.Time
	lastSeen       atomic.Int64

	bwMu      sync.Mutex
	bwWindow  int64
	bwCounter int64

	mu          sync.Mutex
	nextID      uint32
	guests      map[uint32]*guestStream
	uidToStream map[string][]uint32
	closed      bool
	doneChan    chan struct{}
}

type guestStream struct {
	id       uint32
	uid      string
	conn     net.Conn
	sendCh   chan []byte
	doneCh   chan struct{}
	closed   atomic.Bool
	closeOne sync.Once
}

func (g *guestStream) closeConn() bool {
	didClose := false
	g.closeOne.Do(func() {
		didClose = true
		g.closed.Store(true)
		close(g.doneCh)
		_ = g.conn.Close()
	})
	return didClose
}

func (g *guestStream) startWriter(onFail func()) {
	go func() {
		for {
			select {
			case <-g.doneCh:
				return
			case payload := <-g.sendCh:
				_ = g.conn.SetWriteDeadline(time.Now().Add(guestWriteTimeout))
				if _, err := g.conn.Write(payload); err != nil {
					onFail()
					return
				}
			}
		}
	}()
}

func NewRelayServer(cfg RelayConfig, secret []byte) (*RelayServer, error) {
	if cfg.TLSConfig == nil && !cfg.AllowInsecure {
		return nil, errors.New("TLSConfig is required unless AllowInsecure is explicitly enabled for localhost tests")
	}
	v, err := NewTokenVerifier(secret)
	if err != nil {
		return nil, err
	}
	if cfg.MaxSessions <= 0 {
		cfg.MaxSessions = 100
	}
	if cfg.MaxGuestsCap <= 0 {
		cfg.MaxGuestsCap = 15
	}
	if cfg.MaxGlobalConns <= 0 {
		cfg.MaxGlobalConns = cfg.MaxSessions * (cfg.MaxGuestsCap + 1)
		if cfg.MaxGlobalConns < 32 {
			cfg.MaxGlobalConns = 32
		}
	}
	if cfg.MaxHandshakes <= 0 {
		cfg.MaxHandshakes = 64
	}
	if cfg.MaxConnsPerIPPerMin <= 0 {
		cfg.MaxConnsPerIPPerMin = 120
	}
	if cfg.DefaultBpsCap <= 0 {
		cfg.DefaultBpsCap = 60 * 1024 * 1024
	}
	if cfg.SessionMaxAge <= 0 {
		cfg.SessionMaxAge = 4 * time.Hour
	}
	if cfg.HeartbeatEvery <= 0 {
		cfg.HeartbeatEvery = 20 * time.Second
	}
	if cfg.IdleTimeout <= 0 {
		cfg.IdleTimeout = 65 * time.Second
	}
	logger := NewStructuredLogger(cfg.LogWriter)
	logger.silent = cfg.QuietLogs
	return &RelayServer{
		cfg:       cfg,
		verifier:  v,
		logger:    logger,
		limiter:   NewConnRateLimiter(cfg.MaxConnsPerIPPerMin, time.Minute, 10_000),
		hsSem:     make(chan struct{}, cfg.MaxHandshakes),
		startedAt: time.Now(),
		sessions:  make(map[string]*hostSession),
	}, nil
}

func (s *RelayServer) HostListenAddr() string   { return s.hostLn.Addr().String() }
func (s *RelayServer) GuestListenAddr() string  { return s.guestLn.Addr().String() }
func (s *RelayServer) HealthListenAddr() string { return s.healthLn.Addr().String() }
func (s *RelayServer) AdminListenAddr() string {
	if s.adminLn != nil {
		return s.adminLn.Addr().String()
	}
	return s.healthLn.Addr().String()
}

func (s *RelayServer) Start(ctx context.Context) error {
	var err error
	s.hostLn, err = s.listen(s.cfg.HostAddr)
	if err != nil {
		return err
	}
	s.guestLn, err = s.listen(s.cfg.GuestAddr)
	if err != nil {
		_ = s.hostLn.Close()
		return err
	}
	s.healthLn, err = net.Listen("tcp", s.cfg.HealthAddr)
	if err != nil {
		_ = s.hostLn.Close()
		_ = s.guestLn.Close()
		return err
	}

	mux := http.NewServeMux()
	mux.HandleFunc("/healthz", s.handleHealth)
	mux.HandleFunc("/readyz", s.handleReady)
	if s.cfg.AdminAddr != "" {
		s.adminLn, err = net.Listen("tcp", s.cfg.AdminAddr)
		if err != nil {
			_ = s.hostLn.Close()
			_ = s.guestLn.Close()
			_ = s.healthLn.Close()
			return err
		}
		adminMux := http.NewServeMux()
		adminMux.HandleFunc("/internal/sessions/", s.handleAdminSession)
		s.adminSrv = &http.Server{Handler: adminMux, ReadHeaderTimeout: 5 * time.Second}
		go func() { _ = s.adminSrv.Serve(s.adminLn) }()
	} else {
		mux.HandleFunc("/internal/sessions/", s.handleAdminSession)
	}
	s.httpSrv = &http.Server{Handler: mux, ReadHeaderTimeout: 5 * time.Second}

	go s.acceptLoop(ctx, s.hostLn, s.handleHostConn)
	go s.acceptLoop(ctx, s.guestLn, s.handleGuestConn)
	go func() { _ = s.httpSrv.Serve(s.healthLn) }()
	go s.sweeper(ctx)
	s.logger.Log("info", "relay_started", map[string]any{
		"protocolVersion": ControlProtocolVersion,
		"maxSessions":     s.cfg.MaxSessions,
		"maxGlobalConns":  s.cfg.MaxGlobalConns,
		"tls":             s.cfg.TLSConfig != nil,
	})
	return nil
}

func (s *RelayServer) listen(addr string) (net.Listener, error) {
	if s.cfg.TLSConfig != nil {
		return tls.Listen("tcp", addr, s.cfg.TLSConfig)
	}
	return net.Listen("tcp", addr)
}

func (s *RelayServer) Close() {
	if !s.closed.CompareAndSwap(false, true) {
		return
	}
	if s.hostLn != nil {
		_ = s.hostLn.Close()
	}
	if s.guestLn != nil {
		_ = s.guestLn.Close()
	}
	if s.httpSrv != nil {
		_ = s.httpSrv.Close()
	}
	if s.adminSrv != nil {
		_ = s.adminSrv.Close()
	}
	s.mu.Lock()
	list := make([]*hostSession, 0, len(s.sessions))
	for _, hs := range s.sessions {
		list = append(list, hs)
	}
	s.sessions = make(map[string]*hostSession)
	s.mu.Unlock()
	for _, hs := range list {
		s.teardownSession(hs)
	}
	s.logger.Log("info", "relay_stopped", map[string]any{
		"cleanedSessions": s.cleanedSessions.Load(),
	})
}

func (s *RelayServer) acceptLoop(ctx context.Context, ln net.Listener, handler func(net.Conn, func())) {
	for {
		conn, err := ln.Accept()
		if err != nil {
			if ctx.Err() != nil || s.closed.Load() {
				return
			}
			continue
		}
		if s.limiter != nil && !s.limiter.Allow(conn.RemoteAddr().String(), time.Now()) {
			s.rateLimitedConns.Add(1)
			s.failedConnections.Add(1)
			_, _ = io.WriteString(conn, "ERR rate_limited\n")
			_ = conn.Close()
			continue
		}
		if int(s.activeConns.Load()) >= s.cfg.MaxGlobalConns {
			s.failedConnections.Add(1)
			_, _ = io.WriteString(conn, "ERR relay_at_capacity\n")
			_ = conn.Close()
			continue
		}
		select {
		case s.hsSem <- struct{}{}:
			s.activeConns.Add(1)
			go func(c net.Conn) {
				defer s.activeConns.Add(-1)
				var once sync.Once
				releaseHS := func() {
					once.Do(func() { <-s.hsSem })
				}
				defer releaseHS()
				handler(c, releaseHS)
			}(conn)
		default:
			s.failedConnections.Add(1)
			_, _ = io.WriteString(conn, "ERR handshake_busy\n")
			_ = conn.Close()
		}
	}
}

func (s *RelayServer) writeControlError(conn net.Conn, jsonMode bool, requestID, code, message string) {
	if jsonMode {
		_ = WriteControlMessage(conn, ControlMessage{
			Type:      MsgError,
			RequestID: requestID,
			Code:      code,
			Message:   message,
		})
		return
	}
	_, _ = io.WriteString(conn, "ERR "+code+"\n")
}

func (s *RelayServer) handleHostConn(conn net.Conn, releaseHS func()) {
	_ = conn.SetDeadline(time.Now().Add(10 * time.Second))
	reader := bufio.NewReaderSize(conn, MaxControlMessageBytes+64)
	line, err := reader.ReadString('\n')
	if err != nil {
		s.failedConnections.Add(1)
		_, _ = io.WriteString(conn, "ERR bad_hello\n")
		_ = conn.Close()
		return
	}

	trimmed := strings.TrimSpace(line)
	jsonMode := strings.HasPrefix(trimmed, "{")
	var token, reqID, claimedSID string
	if jsonMode {
		msg, parseErr := ParseControlMessage([]byte(trimmed))
		if parseErr != nil {
			s.failedConnections.Add(1)
			code := "bad_control"
			if errors.Is(parseErr, ErrControlVersion) {
				code = "unsupported_version"
			} else if errors.Is(parseErr, ErrControlTooLarge) {
				code = "message_too_large"
			} else if errors.Is(parseErr, ErrControlType) {
				code = "unknown_message_type"
			}
			s.writeControlError(conn, true, "", code, parseErr.Error())
			_ = conn.Close()
			return
		}
		if msg.Type != MsgHostRegister {
			s.failedConnections.Add(1)
			s.writeControlError(conn, true, msg.RequestID, "unexpected_message_type", "expected HOST_REGISTER")
			_ = conn.Close()
			return
		}
		token = strings.TrimSpace(msg.Auth)
		reqID = msg.RequestID
		claimedSID = msg.SessionID
	} else if strings.HasPrefix(line, "HOST_HELLO ") {
		token = strings.TrimSpace(strings.TrimPrefix(line, "HOST_HELLO "))
	} else {
		s.failedConnections.Add(1)
		_, _ = io.WriteString(conn, "ERR bad_hello\n")
		_ = conn.Close()
		return
	}

	claims, err := s.verifier.VerifyAndConsume(token, RoleHost, time.Now())
	if err != nil || (claimedSID != "" && claimedSID != claims.SessionID) {
		s.failedConnections.Add(1)
		s.writeControlError(conn, jsonMode, reqID, "unauthorized", "invalid or expired host authorization")
		_ = conn.Close()
		return
	}

	maxGuests := claims.MaxConnections
	if maxGuests <= 0 || maxGuests > s.cfg.MaxGuestsCap {
		maxGuests = s.cfg.MaxGuestsCap
	}
	bpsCap := claims.MaxBytesPerMin
	if bpsCap <= 0 {
		bpsCap = s.cfg.DefaultBpsCap
	}

	hs := &hostSession{
		id:             claims.SessionID,
		hostUID:        claims.UID,
		conn:           conn,
		jsonControl:    jsonMode,
		maxGuests:      maxGuests,
		maxBytesPerMin: bpsCap,
		createdAt:      time.Now(),
		guests:         make(map[uint32]*guestStream),
		uidToStream:    make(map[string][]uint32),
		doneChan:       make(chan struct{}),
	}
	hs.lastSeen.Store(time.Now().UnixNano())

	s.mu.Lock()
	if len(s.sessions) >= s.cfg.MaxSessions {
		s.mu.Unlock()
		s.failedConnections.Add(1)
		s.writeControlError(conn, jsonMode, reqID, "relay_full", "relay session capacity reached")
		_ = conn.Close()
		return
	}
	if prev, exists := s.sessions[hs.id]; exists {
		delete(s.sessions, hs.id)
		go s.teardownSession(prev)
	}
	s.sessions[hs.id] = hs
	s.mu.Unlock()
	s.totalSessions.Add(1)
	s.relayAllocations.Add(1)

	_ = conn.SetDeadline(time.Time{})
	var ackErr error
	if jsonMode {
		hs.writeMu.Lock()
		ackErr = WriteControlMessage(hs.conn, ControlMessage{
			Type:      MsgHostRegistered,
			SessionID: hs.id,
			RequestID: reqID,
			MaxGuests: maxGuests,
			ExpiresAt: claims.ExpiresAt,
		})
		hs.writeMu.Unlock()
	} else {
		ackErr = hs.writeRaw("OK " + hs.id + "\n")
	}
	if ackErr != nil {
		s.removeAndTeardown(hs)
		return
	}
	releaseHS()
	s.logger.Log("info", "host_registered", map[string]any{
		"sessionId":   hs.id,
		"maxGuests":   maxGuests,
		"jsonControl": jsonMode,
	})

	go s.heartbeatHost(hs)
	s.readHostLoop(hs, reader)
	s.removeAndTeardown(hs)
}

func (s *RelayServer) readHostLoop(hs *hostSession, r io.Reader) {
	for {
		frame, err := ReadFrame(r)
		if err != nil {
			return
		}
		hs.lastSeen.Store(time.Now().UnixNano())
		switch frame.Type {
		case FramePing:
			_ = hs.writeFrame(Frame{Type: FramePong, StreamID: 0})
		case FramePong:
			// Heartbeat acknowledged.
		case FrameData:
			if !hs.consumeBandwidth(int64(len(frame.Payload)), time.Now()) {
				return
			}
			hs.mu.Lock()
			gs := hs.guests[frame.StreamID]
			hs.mu.Unlock()
			if gs != nil && !gs.closed.Load() {
				// Non-blocking enqueue eliminates Head-of-Line blocking from slow/stalled guests.
				select {
				case gs.sendCh <- frame.Payload:
					s.bytesRelayed.Add(int64(len(frame.Payload)))
				case <-gs.doneCh:
					// Guest already closed.
				default:
					// Guest queue full (stalled reader): drop only this guest.
					hs.dropGuest(frame.StreamID, &s.activeGuests)
					_ = hs.writeFrame(Frame{Type: FrameClose, StreamID: frame.StreamID})
				}
			}
		case FrameClose, FrameKick:
			hs.dropGuest(frame.StreamID, &s.activeGuests)
		}
	}
}

func (s *RelayServer) handleGuestConn(conn net.Conn, releaseHS func()) {
	_ = conn.SetDeadline(time.Now().Add(10 * time.Second))
	reader := bufio.NewReaderSize(conn, MaxControlMessageBytes+64)
	line, err := reader.ReadString('\n')
	if err != nil {
		s.failedConnections.Add(1)
		_, _ = io.WriteString(conn, "ERR bad_hello\n")
		_ = conn.Close()
		return
	}

	trimmed := strings.TrimSpace(line)
	jsonMode := strings.HasPrefix(trimmed, "{")
	var token, reqID, claimedSID string
	if jsonMode {
		msg, parseErr := ParseControlMessage([]byte(trimmed))
		if parseErr != nil {
			s.failedConnections.Add(1)
			code := "bad_control"
			if errors.Is(parseErr, ErrControlVersion) {
				code = "unsupported_version"
			} else if errors.Is(parseErr, ErrControlTooLarge) {
				code = "message_too_large"
			} else if errors.Is(parseErr, ErrControlType) {
				code = "unknown_message_type"
			}
			s.writeControlError(conn, true, "", code, parseErr.Error())
			_ = conn.Close()
			return
		}
		if msg.Type == MsgHeartbeat {
			_ = WriteControlMessage(conn, ControlMessage{Type: MsgHeartbeatAck, RequestID: msg.RequestID})
			_ = conn.Close()
			return
		}
		if msg.Type != MsgGuestRequest {
			s.failedConnections.Add(1)
			s.writeControlError(conn, true, msg.RequestID, "unexpected_message_type", "expected GUEST_REQUEST")
			_ = conn.Close()
			return
		}
		token = strings.TrimSpace(msg.Auth)
		reqID = msg.RequestID
		claimedSID = msg.SessionID
	} else if strings.HasPrefix(line, "GUEST_HELLO ") {
		token = strings.TrimSpace(strings.TrimPrefix(line, "GUEST_HELLO "))
	} else {
		s.failedConnections.Add(1)
		_, _ = io.WriteString(conn, "ERR bad_hello\n")
		_ = conn.Close()
		return
	}

	claims, err := s.verifier.VerifyAndConsume(token, RoleGuest, time.Now())
	if err != nil || (claimedSID != "" && claimedSID != claims.SessionID) {
		s.failedConnections.Add(1)
		s.writeControlError(conn, jsonMode, reqID, "unauthorized", "invalid or expired guest authorization")
		_ = conn.Close()
		return
	}

	s.mu.RLock()
	hs := s.sessions[claims.SessionID]
	s.mu.RUnlock()
	if hs == nil {
		s.failedConnections.Add(1)
		s.writeControlError(conn, jsonMode, reqID, "session_offline", "host session is offline")
		_ = conn.Close()
		return
	}

	hs.mu.Lock()
	if hs.closed {
		hs.mu.Unlock()
		s.failedConnections.Add(1)
		s.writeControlError(conn, jsonMode, reqID, "session_closed", "host session is closed")
		_ = conn.Close()
		return
	}
	if len(hs.guests) >= hs.maxGuests {
		hs.mu.Unlock()
		s.failedConnections.Add(1)
		s.writeControlError(conn, jsonMode, reqID, "session_full", "session has reached capacity")
		_ = conn.Close()
		return
	}
	hs.nextID++
	streamID := hs.nextID
	gs := &guestStream{
		id:     streamID,
		uid:    claims.UID,
		conn:   conn,
		sendCh: make(chan []byte, guestSendQueueSize),
		doneCh: make(chan struct{}),
	}
	hs.guests[streamID] = gs
	hs.uidToStream[claims.UID] = append(hs.uidToStream[claims.UID], streamID)
	s.activeGuests.Add(1)
	hs.mu.Unlock()

	_ = conn.SetDeadline(time.Time{})
	gs.startWriter(func() {
		hs.dropGuest(streamID, &s.activeGuests)
		_ = hs.writeFrame(Frame{Type: FrameClose, StreamID: streamID})
	})

	if err := hs.writeFrame(Frame{Type: FrameOpen, StreamID: streamID}); err != nil {
		hs.dropGuest(streamID, &s.activeGuests)
		s.failedConnections.Add(1)
		s.writeControlError(conn, jsonMode, reqID, "host_unreachable", "unable to reach host session")
		return
	}
	if jsonMode {
		if err := WriteControlMessage(conn, ControlMessage{
			Type:      MsgGuestAuthorized,
			SessionID: hs.id,
			RequestID: reqID,
			StreamID:  streamID,
			ExpiresAt: claims.ExpiresAt,
		}); err != nil {
			hs.dropGuest(streamID, &s.activeGuests)
			_ = hs.writeFrame(Frame{Type: FrameClose, StreamID: streamID})
			return
		}
		if err := WriteControlMessage(conn, ControlMessage{
			Type:      MsgGuestConnected,
			SessionID: hs.id,
			RequestID: reqID,
			StreamID:  streamID,
		}); err != nil {
			hs.dropGuest(streamID, &s.activeGuests)
			_ = hs.writeFrame(Frame{Type: FrameClose, StreamID: streamID})
			return
		}
	} else {
		if _, err := io.WriteString(conn, "OK\n"); err != nil {
			hs.dropGuest(streamID, &s.activeGuests)
			_ = hs.writeFrame(Frame{Type: FrameClose, StreamID: streamID})
			return
		}
	}
	releaseHS()

	buf := make([]byte, MaxFrameSize)
	for {
		n, readErr := reader.Read(buf)
		if n > 0 {
			if !hs.consumeBandwidth(int64(n), time.Now()) {
				hs.dropGuest(streamID, &s.activeGuests)
				_ = hs.writeFrame(Frame{Type: FrameClose, StreamID: streamID})
				return
			}
			chunk := make([]byte, n)
			copy(chunk, buf[:n])
			if err := hs.writeFrame(Frame{Type: FrameData, StreamID: streamID, Payload: chunk}); err != nil {
				hs.dropGuest(streamID, &s.activeGuests)
				return
			}
			s.bytesRelayed.Add(int64(n))
		}
		if readErr != nil {
			hs.dropGuest(streamID, &s.activeGuests)
			_ = hs.writeFrame(Frame{Type: FrameClose, StreamID: streamID})
			return
		}
	}
}

func (s *RelayServer) heartbeatHost(hs *hostSession) {
	ticker := time.NewTicker(s.cfg.HeartbeatEvery)
	defer ticker.Stop()
	for {
		select {
		case <-hs.doneChan:
			return
		case <-ticker.C:
			last := time.Unix(0, hs.lastSeen.Load())
			if time.Since(last) > s.cfg.IdleTimeout || time.Since(hs.createdAt) > s.cfg.SessionMaxAge {
				s.removeAndTeardown(hs)
				return
			}
			if err := hs.writeFrame(Frame{Type: FramePing, StreamID: 0}); err != nil {
				s.removeAndTeardown(hs)
				return
			}
		}
	}
}

func (s *RelayServer) sweeper(ctx context.Context) {
	ticker := time.NewTicker(15 * time.Second)
	defer ticker.Stop()
	for {
		select {
		case <-ctx.Done():
			return
		case <-ticker.C:
			var stale []*hostSession
			now := time.Now()
			s.mu.RLock()
			for _, hs := range s.sessions {
				last := time.Unix(0, hs.lastSeen.Load())
				if now.Sub(last) > s.cfg.IdleTimeout || now.Sub(hs.createdAt) > s.cfg.SessionMaxAge {
					stale = append(stale, hs)
				}
			}
			s.mu.RUnlock()
			for _, hs := range stale {
				s.removeAndTeardown(hs)
			}
		}
	}
}

func (s *RelayServer) removeAndTeardown(hs *hostSession) {
	s.mu.Lock()
	if cur, ok := s.sessions[hs.id]; ok && cur == hs {
		delete(s.sessions, hs.id)
	}
	s.mu.Unlock()
	s.teardownSession(hs)
}

func (s *RelayServer) teardownSession(hs *hostSession) {
	hs.mu.Lock()
	if hs.closed {
		hs.mu.Unlock()
		return
	}
	hs.closed = true
	guests := make([]*guestStream, 0, len(hs.guests))
	for _, g := range hs.guests {
		guests = append(guests, g)
	}
	hs.guests = make(map[uint32]*guestStream)
	hs.uidToStream = make(map[string][]uint32)
	close(hs.doneChan)
	hs.mu.Unlock()

	for _, g := range guests {
		if g.closeConn() {
			s.activeGuests.Add(-1)
		}
	}
	if hs.jsonControl {
		hs.writeMu.Lock()
		_ = WriteControlMessage(hs.conn, ControlMessage{
			Type:      MsgSessionClosed,
			SessionID: hs.id,
		})
		hs.writeMu.Unlock()
	}
	_ = hs.conn.Close()
	durMs := time.Since(hs.createdAt).Milliseconds()
	s.lastSessionDurMs.Store(durMs)
	s.cleanedSessions.Add(1)
	s.logger.Log("info", "session_cleaned", map[string]any{
		"sessionId":  hs.id,
		"durationMs": durMs,
		"guests":     len(guests),
	})
}

func (hs *hostSession) dropGuest(streamID uint32, counter *atomic.Int64) {
	hs.mu.Lock()
	gs, exists := hs.guests[streamID]
	if exists {
		delete(hs.guests, streamID)
		if ids := hs.uidToStream[gs.uid]; len(ids) > 0 {
			kept := ids[:0]
			for _, id := range ids {
				if id != streamID {
					kept = append(kept, id)
				}
			}
			if len(kept) == 0 {
				delete(hs.uidToStream, gs.uid)
			} else {
				hs.uidToStream[gs.uid] = kept
			}
		}
	}
	hs.mu.Unlock()
	if exists && gs.closeConn() {
		counter.Add(-1)
	}
}

func (hs *hostSession) kickGuestByUID(guestUID string, counter *atomic.Int64) int {
	hs.mu.Lock()
	ids := append([]uint32(nil), hs.uidToStream[guestUID]...)
	hs.mu.Unlock()
	kicked := 0
	for _, id := range ids {
		hs.dropGuest(id, counter)
		_ = hs.writeFrame(Frame{Type: FrameKick, StreamID: id})
		kicked++
	}
	return kicked
}

func (hs *hostSession) writeRaw(msg string) error {
	hs.writeMu.Lock()
	defer hs.writeMu.Unlock()
	_, err := io.WriteString(hs.conn, msg)
	return err
}

func (hs *hostSession) writeFrame(f Frame) error {
	hs.writeMu.Lock()
	defer hs.writeMu.Unlock()
	return WriteFrame(hs.conn, f)
}

func (hs *hostSession) consumeBandwidth(n int64, now time.Time) bool {
	hs.bwMu.Lock()
	defer hs.bwMu.Unlock()
	window := now.Unix() / 60
	if window != hs.bwWindow {
		hs.bwWindow = window
		hs.bwCounter = 0
	}
	if hs.bwCounter+n > hs.maxBytesPerMin {
		return false
	}
	hs.bwCounter += n
	return true
}

func (s *RelayServer) handleHealth(w http.ResponseWriter, _ *http.Request) {
	s.mu.RLock()
	activeSessions := len(s.sessions)
	s.mu.RUnlock()
	ready := !s.closed.Load() && s.hostLn != nil && s.guestLn != nil && activeSessions < s.cfg.MaxSessions
	w.Header().Set("Content-Type", "application/json")
	_ = json.NewEncoder(w).Encode(map[string]any{
		"status":                "ok",
		"ready":                 ready,
		"protocolVersion":       ControlProtocolVersion,
		"activeSessions":        activeSessions,
		"totalSessions":         s.totalSessions.Load(),
		"activeGuests":          s.activeGuests.Load(),
		"activeConnections":     s.activeConns.Load(),
		"relayAllocations":      s.relayAllocations.Load(),
		"failedConnections":     s.failedConnections.Load(),
		"cleanedSessions":       s.cleanedSessions.Load(),
		"rateLimitedConns":      s.rateLimitedConns.Load(),
		"bytesRelayed":          s.bytesRelayed.Load(),
		"lastSessionDurationMs": s.lastSessionDurMs.Load(),
		"uptimeSeconds":         int64(time.Since(s.startedAt).Seconds()),
	})
}

func (s *RelayServer) handleReady(w http.ResponseWriter, _ *http.Request) {
	s.mu.RLock()
	activeSessions := len(s.sessions)
	s.mu.RUnlock()
	ready := !s.closed.Load() && s.hostLn != nil && s.guestLn != nil && activeSessions < s.cfg.MaxSessions
	w.Header().Set("Content-Type", "application/json")
	if !ready {
		w.WriteHeader(http.StatusServiceUnavailable)
	}
	_ = json.NewEncoder(w).Encode(map[string]any{
		"ready":           ready,
		"protocolVersion": ControlProtocolVersion,
		"activeSessions":  activeSessions,
		"maxSessions":     s.cfg.MaxSessions,
	})
}

func (s *RelayServer) handleAdminSession(w http.ResponseWriter, r *http.Request) {
	if r.Method != http.MethodPost {
		http.Error(w, "not found", http.StatusNotFound)
		return
	}
	if len(s.cfg.AdminSecret) < MinSecretBytes {
		http.Error(w, "admin endpoint disabled", http.StatusForbidden)
		return
	}
	got := strings.TrimPrefix(r.Header.Get("Authorization"), "Bearer ")
	if subtle.ConstantTimeCompare([]byte(got), []byte(s.cfg.AdminSecret)) != 1 {
		http.Error(w, "unauthorized", http.StatusUnauthorized)
		return
	}
	rest := strings.TrimPrefix(r.URL.Path, "/internal/sessions/")
	parts := strings.Split(rest, "/")
	if len(parts) == 2 && parts[1] == "stop" && parts[0] != "" {
		sid := parts[0]
		s.mu.Lock()
		hs, ok := s.sessions[sid]
		if ok {
			delete(s.sessions, sid)
		}
		s.mu.Unlock()
		if ok {
			s.teardownSession(hs)
		}
		w.Header().Set("Content-Type", "application/json")
		_ = json.NewEncoder(w).Encode(map[string]any{"stopped": ok, "sessionId": sid})
		return
	}
	if len(parts) == 3 && parts[1] == "kick" && parts[0] != "" && parts[2] != "" {
		sid, guestUID := parts[0], parts[2]
		s.mu.RLock()
		hs, ok := s.sessions[sid]
		s.mu.RUnlock()
		kicked := 0
		if ok {
			kicked = hs.kickGuestByUID(guestUID, &s.activeGuests)
		}
		w.Header().Set("Content-Type", "application/json")
		_ = json.NewEncoder(w).Encode(map[string]any{"kicked": kicked, "sessionId": sid, "guestUid": guestUID})
		return
	}
	http.Error(w, "not found", http.StatusNotFound)
}
