package main

import (
	"bytes"
	"encoding/json"
	"errors"
	"io"
	"log"
	"net"
	"os"
	"strings"
	"sync"
	"time"
)

const (
	ControlProtocolVersion = 1
	MaxControlMessageBytes = 4096

	// Control message types (Phase 9 versioned relay protocol v1)
	MsgHostRegister     = "HOST_REGISTER"
	MsgHostRegistered   = "HOST_REGISTERED"
	MsgGuestRequest     = "GUEST_REQUEST"
	MsgGuestAuthorized  = "GUEST_AUTHORIZED"
	MsgGuestConnected   = "GUEST_CONNECTED"
	MsgSessionStatus    = "SESSION_STATUS"
	MsgHeartbeat        = "HEARTBEAT"
	MsgHeartbeatAck     = "HEARTBEAT_ACK"
	MsgConnectionClosed = "CONNECTION_CLOSED"
	MsgSessionClosed    = "SESSION_CLOSED"
	MsgError            = "ERROR"
)

var (
	ErrControlTooLarge  = errors.New("control message exceeds maximum size")
	ErrControlMalformed = errors.New("malformed control message")
	ErrControlVersion   = errors.New("unsupported protocol version")
	ErrControlType      = errors.New("unknown control message type")
)

var validControlTypes = map[string]bool{
	MsgHostRegister:     true,
	MsgHostRegistered:   true,
	MsgGuestRequest:     true,
	MsgGuestAuthorized:  true,
	MsgGuestConnected:   true,
	MsgSessionStatus:    true,
	MsgHeartbeat:        true,
	MsgHeartbeatAck:     true,
	MsgConnectionClosed: true,
	MsgSessionClosed:    true,
	MsgError:            true,
}

// ControlMessage is the strict versioned v1 JSON control envelope for Abyss Relay.
// Disallows unknown fields so arbitrary destination/proxy injection attempts fail closed.
type ControlMessage struct {
	Version   int    `json:"v"`
	Type      string `json:"type"`
	SessionID string `json:"sessionId,omitempty"`
	RequestID string `json:"requestId,omitempty"`
	Auth      string `json:"auth,omitempty"`
	ExpiresAt int64  `json:"expiresAt,omitempty"`
	StreamID  uint32 `json:"streamId,omitempty"`
	Guests    int    `json:"guests,omitempty"`
	MaxGuests int    `json:"maxGuests,omitempty"`
	Code      string `json:"code,omitempty"`
	Message   string `json:"message,omitempty"`
}

// ParseControlMessage strictly parses and validates a single JSON control line.
func ParseControlMessage(line []byte) (ControlMessage, error) {
	var msg ControlMessage
	trimmed := bytes.TrimSpace(line)
	if len(trimmed) == 0 {
		return msg, ErrControlMalformed
	}
	if len(trimmed) > MaxControlMessageBytes {
		return msg, ErrControlTooLarge
	}
	dec := json.NewDecoder(bytes.NewReader(trimmed))
	dec.DisallowUnknownFields()
	if err := dec.Decode(&msg); err != nil {
		return msg, ErrControlMalformed
	}
	// Reject trailing garbage after JSON object.
	var trailing any
	if err := dec.Decode(&trailing); err != io.EOF {
		return msg, ErrControlMalformed
	}
	if msg.Version != ControlProtocolVersion {
		return msg, ErrControlVersion
	}
	if !validControlTypes[msg.Type] {
		return msg, ErrControlType
	}
	if len(msg.SessionID) > 128 || len(msg.RequestID) > 128 || len(msg.Auth) > MaxTokenLength || len(msg.Code) > 64 || len(msg.Message) > 256 {
		return msg, ErrControlMalformed
	}
	return msg, nil
}

// WriteControlMessage encodes and writes a newline-delimited v1 control message.
func WriteControlMessage(w io.Writer, msg ControlMessage) error {
	msg.Version = ControlProtocolVersion
	raw, err := json.Marshal(msg)
	if err != nil {
		return err
	}
	if len(raw) > MaxControlMessageBytes {
		return ErrControlTooLarge
	}
	raw = append(raw, '\n')
	_, err = w.Write(raw)
	return err
}

// StructuredLogger emits secret-safe JSON log lines.
type StructuredLogger struct {
	mu     sync.Mutex
	logger *log.Logger
	silent bool
}

func NewStructuredLogger(out io.Writer) *StructuredLogger {
	if out == nil {
		out = os.Stdout
	}
	return &StructuredLogger{logger: log.New(out, "", 0)}
}

var forbiddenLogKeySubstrings = []string{"token", "secret", "password", "auth", "invite", "ticket", "cookie"}

func (l *StructuredLogger) Log(level, event string, fields map[string]any) {
	if l == nil || l.silent {
		return
	}
	entry := map[string]any{
		"ts":    time.Now().UTC().Format(time.RFC3339Nano),
		"level": level,
		"event": event,
	}
	for k, v := range fields {
		lk := strings.ToLower(k)
		redacted := false
		for _, bad := range forbiddenLogKeySubstrings {
			if strings.Contains(lk, bad) {
				redacted = true
				break
			}
		}
		if redacted {
			entry[k] = "[REDACTED]"
		} else {
			entry[k] = v
		}
	}
	raw, err := json.Marshal(entry)
	if err != nil {
		return
	}
	l.mu.Lock()
	l.logger.Println(string(raw))
	l.mu.Unlock()
}

// ConnRateLimiter enforces bounded sliding-window connection rate limits per remote IP.
type ConnRateLimiter struct {
	mu      sync.Mutex
	window  time.Duration
	maxHits int
	maxKeys int
	buckets map[string][]time.Time
}

func NewConnRateLimiter(maxPerMin int, window time.Duration, maxKeys int) *ConnRateLimiter {
	if maxPerMin <= 0 {
		maxPerMin = 60
	}
	if window <= 0 {
		window = time.Minute
	}
	if maxKeys <= 0 {
		maxKeys = 10_000
	}
	return &ConnRateLimiter{
		window:  window,
		maxHits: maxPerMin,
		maxKeys: maxKeys,
		buckets: make(map[string][]time.Time),
	}
}

func (rl *ConnRateLimiter) Allow(remoteAddr string, now time.Time) bool {
	if rl == nil {
		return true
	}
	host := remoteAddr
	if h, _, err := net.SplitHostPort(remoteAddr); err == nil {
		host = h
	}
	if host == "" {
		host = "unknown"
	}
	cutoff := now.Add(-rl.window)

	rl.mu.Lock()
	defer rl.mu.Unlock()

	if len(rl.buckets) >= rl.maxKeys {
		// Evict stale keys before refusing new ones.
		for k, times := range rl.buckets {
			kept := times[:0]
			for _, t := range times {
				if t.After(cutoff) {
					kept = append(kept, t)
				}
			}
			if len(kept) == 0 {
				delete(rl.buckets, k)
			} else {
				rl.buckets[k] = kept
			}
		}
		if len(rl.buckets) >= rl.maxKeys {
			if _, ok := rl.buckets[host]; !ok {
				return false
			}
		}
	}

	hits := rl.buckets[host]
	kept := hits[:0]
	for _, t := range hits {
		if t.After(cutoff) {
			kept = append(kept, t)
		}
	}
	if len(kept) >= rl.maxHits {
		rl.buckets[host] = kept
		return false
	}
	rl.buckets[host] = append(kept, now)
	return true
}
